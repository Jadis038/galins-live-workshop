package com.dsh.livephoto;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 应用内更新检查：直连 GitHub，失败自动走镜像。
 *
 * 版本信息来自仓库根目录的 version.json（走 jsDelivr 与 raw 镜像，无 API 限流），
 * 全部失败时再退到 GitHub Release API。
 */
final class UpdateChecker {

    /** 仓库（小写，用于 URL） */
    static final String OWNER = "Jadis038";
    static final String REPO = "galins-live-workshop";
    static final String BRANCH = "main";

    static final class Info {
        int versionCode;
        String versionName = "";
        String apkUrl = "";
        String apkMirror = "";
        String size = "";
        String changelog = "";
        String source = "";
        boolean newer;
    }

    interface Callback {
        void onResult(Info info);
    }

    interface Progress {
        void onProgress(int percent);
    }

    private UpdateChecker() {
    }

    /** version.json 的候选地址：raw 优先（缓存短），jsDelivr 次之，最后镜像；全部带时间戳破缓存 */
    static List<String> manifestUrls() {
        long t = System.currentTimeMillis();
        String q = "?t=" + t;
        List<String> urls = new ArrayList<String>();
        urls.add("https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/" + BRANCH
                + "/version.json" + q);
        urls.add("https://cdn.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + BRANCH + "/version.json" + q);
        urls.add("https://fastly.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + BRANCH + "/version.json" + q);
        urls.add("https://gh-proxy.com/https://raw.githubusercontent.com/"
                + OWNER + "/" + REPO + "/" + BRANCH + "/version.json" + q);
        urls.add("https://ghfast.top/https://raw.githubusercontent.com/"
                + OWNER + "/" + REPO + "/" + BRANCH + "/version.json" + q);
        urls.add("https://ghproxy.net/https://raw.githubusercontent.com/"
                + OWNER + "/" + REPO + "/" + BRANCH + "/version.json" + q);
        urls.add("https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest?t=" + t);
        return urls;
    }

    static int installedVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    static String installedVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return String.valueOf(pi.versionName);
        } catch (Throwable t) {
            return "?";
        }
    }

    /** 在后台线程调用 */
    static Info check(Context ctx) {
        int local = installedVersionCode(ctx);
        Info best = null;
        for (String url : manifestUrls()) {
            String body = fetchText(url);
            if (body == null || body.length() == 0) {
                continue;
            }
            Info info = parse(body, url.contains("api.github.com"));
            if (info == null) {
                continue;
            }
            info.source = url;
            info.newer = info.versionCode > local;
            if (best == null || info.versionCode > best.versionCode) {
                best = info;
            }
            if (info.newer) {
                return info;   // 找到更新的就停
            }
        }
        if (best == null) {
            return null;
        }
        best.newer = false;
        return best;
    }

    private static Info parse(String body, boolean isReleaseApi) {
        try {
            JSONObject o = new JSONObject(body);
            Info info = new Info();
            if (isReleaseApi) {
                String tag = o.optString("tag_name", "");
                info.versionName = tag.startsWith("v") ? tag.substring(1) : tag;
                info.versionCode = parseCode(o.optString("body", ""));
                info.changelog = o.optString("body", "");
                info.size = "";
                org.json.JSONArray assets = o.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a == null) {
                            continue;
                        }
                        String name = a.optString("name", "");
                        if (name.toLowerCase(Locale.US).endsWith(".apk")) {
                            info.apkUrl = a.optString("browser_download_url", "");
                            long size = a.optLong("size", 0);
                            if (size > 0) {
                                info.size = size / 1024 + " KB";
                            }
                            break;
                        }
                    }
                }
                return info.apkUrl.length() > 0 ? info : null;
            }
            info.versionCode = o.optInt("versionCode", 0);
            info.versionName = o.optString("versionName", "");
            info.apkUrl = o.optString("apkUrl", "");
            info.apkMirror = o.optString("apkMirror", "");
            info.size = o.optString("size", "");
            info.changelog = o.optString("changelog", "");
            if (info.versionCode <= 0 || info.apkUrl.length() == 0) {
                return null;
            }
            return info;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Release 说明里写 "versionCode=22" 也能取到 */
    private static int parseCode(String text) {
        if (text == null) {
            return 0;
        }
        int idx = text.indexOf("versionCode=");
        if (idx < 0) {
            idx = text.indexOf("versionCode:");
        }
        if (idx < 0) {
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = idx + 12; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        try {
            return sb.length() == 0 ? 0 : Integer.parseInt(sb.toString());
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 依次尝试直连与镜像下载 APK，返回本地文件；失败返回 null */
    static File download(Context ctx, Info info, Progress progress) {
        List<String> urls = new ArrayList<String>();
        if (info.apkUrl.length() > 0) {
            urls.add(info.apkUrl);
        }
        if (info.apkMirror != null && info.apkMirror.length() > 0) {
            urls.add(info.apkMirror);
        }
        if (info.apkUrl.contains("github.com/")) {
            urls.add("https://gh-proxy.com/" + info.apkUrl);
            urls.add("https://ghfast.top/" + info.apkUrl);
            urls.add("https://ghproxy.net/" + info.apkUrl);
        }
        File out = new File(ctx.getCacheDir(), "update_" + info.versionCode + ".apk");
        for (String url : urls) {
            if (downloadTo(url, out, progress)) {
                return out;
            }
        }
        //noinspection ResultOfMethodCallIgnored
        out.delete();
        return null;
    }

    private static boolean downloadTo(String urlString, File out, Progress progress) {
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "GalinaLiveWorkshop/" + Build.VERSION.SDK_INT);
            conn.connect();
            int code = conn.getResponseCode();
            if (code != 200) {
                return false;
            }
            long total = conn.getContentLength();
            in = conn.getInputStream();
            fos = new FileOutputStream(out);
            byte[] buf = new byte[64 * 1024];
            long done = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                done += n;
                if (progress != null && total > 0) {
                    progress.onProgress((int) (done * 100 / total));
                }
            }
            fos.flush();
            return out.length() > 100 * 1024;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (fos != null) {
                    fos.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static String fetchText(String urlString) {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "GalinaLiveWorkshop");
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code != 200) {
                return null;
            }
            in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 256 * 1024) {
                    break;
                }
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}