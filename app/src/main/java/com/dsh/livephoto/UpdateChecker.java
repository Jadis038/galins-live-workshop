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
    /** 是否检测到 VPN（决定更新源顺序：VPN 走 GitHub 直连，否则默认走镜像） */
    static boolean isVpnActive(Context ctx) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 21) {
                for (android.net.Network n : cm.getAllNetworks()) {
                    android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                    if (caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) {
                        return true;
                    }
                }
            }
            try {
                android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni != null && ni.getType() == android.net.ConnectivityManager.TYPE_VPN) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** version.json 的候选地址：无 VPN 默认镜像优先；有 VPN 走 GitHub 直连优先 */
    static List<String> manifestUrls(Context ctx) {
        long t = System.currentTimeMillis();
        String q = "?t=" + t;
        boolean vpn = isVpnActive(ctx);
        List<String> direct = new ArrayList<String>();
        direct.add("https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/" + BRANCH
                + "/version.json" + q);
        direct.add("https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest?t=" + t);
        List<String> mirror = new ArrayList<String>();
        mirror.add("https://gh-proxy.com/https://raw.githubusercontent.com/"
                + OWNER + "/" + REPO + "/" + BRANCH + "/version.json" + q);
        mirror.add("https://ghfast.top/https://raw.githubusercontent.com/"
                + OWNER + "/" + REPO + "/" + BRANCH + "/version.json" + q);
        mirror.add("https://ghproxy.net/https://raw.githubusercontent.com/"
                + OWNER + "/" + REPO + "/" + BRANCH + "/version.json" + q);
        mirror.add("https://cdn.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + BRANCH
                + "/version.json" + q);
        mirror.add("https://fastly.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + BRANCH
                + "/version.json" + q);
        List<String> urls = new ArrayList<String>();
        if (vpn) {
            urls.addAll(direct);
            urls.addAll(mirror);
        } else {
            urls.addAll(mirror);
            urls.addAll(direct);
        }
        android.util.Log.i("LPS", "update source=" + (vpn ? "github(vpn)" : "mirror"));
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
        for (String url : manifestUrls(ctx)) {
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
        boolean vpn = isVpnActive(ctx);
        List<String> direct = new ArrayList<String>();
        List<String> mirror = new ArrayList<String>();
        if (info.apkUrl.length() > 0) {
            if (vpn) {
                direct.add(info.apkUrl);
            } else if (info.apkUrl.contains("github.com/")) {
                mirror.add("https://gh-proxy.com/" + info.apkUrl);
            } else {
                mirror.add(info.apkUrl);
            }
        }
        if (info.apkMirror != null && info.apkMirror.length() > 0) {
            mirror.add(info.apkMirror);
        }
        if (info.apkUrl.contains("github.com/")) {
            mirror.add("https://ghfast.top/" + info.apkUrl);
            mirror.add("https://ghproxy.net/" + info.apkUrl);
            if (vpn) {
                direct.add(info.apkUrl);
            }
        }
        List<String> urls = new ArrayList<String>();
        if (vpn) {
            urls.addAll(direct);
            urls.addAll(mirror);
        } else {
            urls.addAll(mirror);
            urls.addAll(direct);
        }
        android.util.Log.i("LPS", "apk download: source=" + (vpn ? "github(vpn)" : "mirror")
                + " urls=" + urls.size());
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