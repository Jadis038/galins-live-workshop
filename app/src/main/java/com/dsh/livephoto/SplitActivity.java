package com.dsh.livephoto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 实况拆解界面：把一张实况照片拆成「封面图 + 视频」并各自存进相册。 */
public class SplitActivity extends Activity implements View.OnClickListener {

    static final String EXTRA_URI = "src_uri";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private LiquidBackdropView splitBackdrop;
    private View splitTopBar;
    private View splitBottomDock;
    private LiquidGlassFrame splitPreviewStage;
    private LiquidGlassLayout splitMetaCard;

    private ImageView ivCover;
    private TextView tvHint;
    private LiquidGlassButton tvBrand;
    private TextView tvMetaRes;
    private TextView tvMetaImgSize;
    private TextView tvMetaVidSize;
    private TextView tvMetaOffset;
    private View rowMetaOffset;
    private View divMetaOffset;
    private TextView tvStatus;
    private ProgressBar progress;
    private LiquidGlassButton btnSave;
    private LiquidGlassButton btnBack;

    private Uri sourceUri;
    private File cacheFile;
    private LivePhotoSplitter.Result result;
    private Bitmap coverBitmap;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();
        setContentView(R.layout.activity_split);

        splitBackdrop = (LiquidBackdropView) findViewById(R.id.splitBackdrop);
        splitTopBar = findViewById(R.id.splitTopBar);
        splitBottomDock = findViewById(R.id.splitBottomDock);
        splitPreviewStage = (LiquidGlassFrame) findViewById(R.id.splitPreviewStage);
        splitMetaCard = (LiquidGlassLayout) findViewById(R.id.splitMetaCard);

        ivCover = (ImageView) findViewById(R.id.ivSplitCover);
        tvHint = (TextView) findViewById(R.id.tvSplitHint);
        tvBrand = (LiquidGlassButton) findViewById(R.id.tvSplitBrand);
        tvMetaRes = (TextView) findViewById(R.id.tvMetaRes);
        tvMetaImgSize = (TextView) findViewById(R.id.tvMetaImgSize);
        tvMetaVidSize = (TextView) findViewById(R.id.tvMetaVidSize);
        tvMetaOffset = (TextView) findViewById(R.id.tvMetaOffset);
        rowMetaOffset = findViewById(R.id.rowMetaOffset);
        divMetaOffset = findViewById(R.id.divMetaOffset);
        tvStatus = (TextView) findViewById(R.id.tvSplitStatus);
        progress = (ProgressBar) findViewById(R.id.pbSplit);
        btnSave = (LiquidGlassButton) findViewById(R.id.btnSaveSplit);
        btnBack = (LiquidGlassButton) findViewById(R.id.btnSplitBack);

        splitPreviewStage.setLiquidStyle(LiquidGlassHelper.Style.PREVIEW_FRAME, 24f);
        splitMetaCard.setLiquidStyle(LiquidGlassHelper.Style.CARD, 24f);
        tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_DARK);
        btnBack.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnBack.setIcon(R.drawable.ic_back, 15, 0xFF0E1525);
        btnSave.setLiquidStyle(LiquidGlassHelper.Style.PILL_PRIMARY);
        btnSave.setIcon(R.drawable.ic_export_split, 18, 0xFFFFFFFF);

        applyWindowInsets();

        btnSave.setOnClickListener(this);
        btnBack.setOnClickListener(this);

        String uriString = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_URI);
        if (uriString == null) {
            finish();
            return;
        }
        sourceUri = Uri.parse(uriString);
        btnSave.setEnabled(false);
        load();
    }

    private void setupEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= 21) {
            Window w = getWindow();
            w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                    | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    private void applyWindowInsets() {
        final View root = findViewById(R.id.rootSplit);
        final float d = getResources().getDisplayMetrics().density;
        final int baseTop = Math.round(8 * d);
        final int baseBot = Math.round(14 * d);
        if (Build.VERSION.SDK_INT >= 20 && root != null) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int st = insets.getSystemWindowInsetTop();
                    int sb = insets.getSystemWindowInsetBottom();
                    if (splitTopBar != null) {
                        splitTopBar.setPadding(splitTopBar.getPaddingLeft(), st + baseTop,
                                splitTopBar.getPaddingRight(), splitTopBar.getPaddingBottom());
                    }
                    if (splitBottomDock != null) {
                        splitBottomDock.setPadding(splitBottomDock.getPaddingLeft(),
                                splitBottomDock.getPaddingTop(),
                                splitBottomDock.getPaddingRight(), sb + baseBot);
                    }
                    return insets;
                }
            });
        }
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.btnSplitBack) {
            finish();
        } else if (id == R.id.btnSaveSplit) {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            save();
        }
    }

    // ------------------------------------------------------------ 载入与分析

    private void load() {
        setBusy(true);
        tvStatus.setText("正在读取实况照片…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    cacheFile = copyToCache(sourceUri);
                    final LivePhotoSplitter.Result r = LivePhotoSplitter.analyze(cacheFile.getAbsolutePath());
                    result = r;
                    final Bitmap preview = decodePreview(cacheFile, r);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            applyResult(r, preview);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            tvStatus.setText("读取失败：" + t.getMessage());
                            tvHint.setText("无法解析这张图");
                        }
                    });
                }
            }
        });
    }

    private void applyResult(LivePhotoSplitter.Result r, Bitmap preview) {
        coverBitmap = preview;
        if (preview != null) {
            ivCover.setImageBitmap(preview);
            tvHint.setVisibility(View.GONE);
            if (splitBackdrop != null) {
                splitBackdrop.adaptToBitmap(preview);
            }
        } else {
            tvHint.setText("无法预览这张图的封面");
        }

        tvBrand.setVisibility(View.VISIBLE);
        tvBrand.setText(r.hasVideo()
                ? r.brand
                : r.brand + " · 无内嵌视频");

        if (r.imageWidth > 0 && r.imageHeight > 0) {
            tvMetaRes.setText(r.imageWidth + " × " + r.imageHeight + "（原分辨率）");
        } else {
            tvMetaRes.setText("未知");
        }
        tvMetaImgSize.setText(LivePhotoSplitter.humanBytes(r.imageLength));
        if (r.hasVideo()) {
            tvMetaVidSize.setText(LivePhotoSplitter.humanBytes(r.videoLength));
            tvMetaOffset.setText("第 " + r.videoOffset + " 字节");
            rowMetaOffset.setVisibility(View.VISIBLE);
            divMetaOffset.setVisibility(View.VISIBLE);
        } else {
            tvMetaVidSize.setText("未检测到内嵌视频");
            rowMetaOffset.setVisibility(View.GONE);
            divMetaOffset.setVisibility(View.GONE);
        }

        if (r.hasVideo()) {
            btnSave.setEnabled(true);
            btnSave.setText(R.string.split_save);
            tvStatus.setText("点击下方按钮，把封面与视频按原分辨率分别存入相册。");
        } else if (r.kind == LivePhotoSplitter.KIND_HEIC) {
            btnSave.setEnabled(true);
            btnSave.setText(R.string.split_save_cover_only);
            tvStatus.setText("这张 HEIC 里没有内嵌视频（iOS 实况是图片 + 单独 MOV），只能导出封面。");
        } else {
            btnSave.setEnabled(false);
            btnSave.setText(R.string.split_save);
            tvStatus.setText("没有可拆解的内容。");
        }
    }

    // ------------------------------------------------------------ 保存

    private void save() {
        if (busy || result == null || cacheFile == null) {
            return;
        }
        final boolean hasVideo = result.hasVideo();
        setBusy(true);
        tvStatus.setText("正在导出…");
        final LivePhotoSplitter.Result r = result;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final StringBuilder msg = new StringBuilder();
                try {
                    // 封面
                    String imgName = MediaSaver.newName("IMG_", "jpg");
                    MediaSaver.Target imgTarget =
                            MediaSaver.open(SplitActivity.this, imgName, "image/jpeg", false);
                    try {
                        if (r.kind == LivePhotoSplitter.KIND_JPEG) {
                            LivePhotoSplitter.copyImage(cacheFile.getAbsolutePath(), r, imgTarget.out);
                        } else {
                            // HEIC：解码后按原分辨率压成 JPEG
                            Bitmap bmp = decodeFull(cacheFile);
                            if (bmp == null) {
                                throw new IOException("无法解码 HEIC 封面");
                            }
                            bmp.compress(Bitmap.CompressFormat.JPEG, 95, imgTarget.out);
                            bmp.recycle();
                        }
                    } finally {
                        imgTarget.out.flush();
                    }
                    Uri imgUri = MediaSaver.finish(SplitActivity.this, imgTarget);
                    msg.append("封面已保存：").append(imgTarget.displayPath);
                    if (imgUri == null) {
                        msg.append("（未能登记到相册）");
                    }

                    // 视频
                    if (hasVideo) {
                        msg.append("\n");
                        String vidName = MediaSaver.newName("IMGV_", "mp4");
                        MediaSaver.Target vidTarget =
                                MediaSaver.open(SplitActivity.this, vidName, "video/mp4", true);
                        try {
                            LivePhotoSplitter.copyVideo(cacheFile.getAbsolutePath(), r, vidTarget.out);
                        } finally {
                            vidTarget.out.flush();
                        }
                        Uri vidUri = MediaSaver.finish(SplitActivity.this, vidTarget);
                        msg.append("视频已保存：").append(vidTarget.displayPath);
                        if (vidUri == null) {
                            msg.append("（未能登记到相册）");
                        }
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            tvStatus.setText(msg.toString());
                            new AlertDialog.Builder(SplitActivity.this)
                                    .setTitle("拆解完成")
                                    .setMessage(msg.toString())
                                    .setPositiveButton("知道了", null)
                                    .show();
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            String m = t.getMessage() == null ? t.toString() : t.getMessage();
                            tvStatus.setText("导出失败：" + m);
                            new AlertDialog.Builder(SplitActivity.this)
                                    .setTitle("导出失败")
                                    .setMessage(m)
                                    .setPositiveButton("知道了", null)
                                    .show();
                        }
                    });
                }
            }
        });
    }

    // ------------------------------------------------------------ 工具

    private void setBusy(boolean b) {
        busy = b;
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        btnSave.setEnabled(!b && result != null
                && (result.hasVideo() || result.kind == LivePhotoSplitter.KIND_HEIC));
        btnBack.setEnabled(!b);
    }

    private File copyToCache(Uri uri) throws IOException {
        ContentResolver cr = getContentResolver();
        String name = "split_src_" + System.currentTimeMillis()
                + (guessExt(uri));
        File f = new File(getCacheDir(), name);
        ParcelFileDescriptor pfd = IoUtil.openReadFd(this, uri);
        if (pfd == null) {
            throw new IOException("无法打开所选图片");
        }
        InputStream in = new FileInputStream(pfd.getFileDescriptor());
        FileOutputStream out = new FileOutputStream(f);
        try {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } finally {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
            try {
                in.close();
            } catch (Throwable ignored) {
            }
            try {
                pfd.close();
            } catch (Throwable ignored) {
            }
        }
        return f;
    }

    private static String guessExt(Uri uri) {
        String s = uri.toString().toLowerCase(Locale.US);
        if (s.contains(".heic") || s.contains(".heif")) {
            return ".heic";
        }
        if (s.contains(".png")) {
            return ".png";
        }
        return ".jpg";
    }

    private Bitmap decodePreview(File f, LivePhotoSplitter.Result r) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            int w = bounds.outWidth > 0 ? bounds.outWidth : r.imageWidth;
            int h = bounds.outHeight > 0 ? bounds.outHeight : r.imageHeight;
            int sample = 1;
            while (w / sample > 1400 || h / sample > 1400) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap decodeFull(File f) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (cacheFile != null) {
            //noinspection ResultOfMethodCallIgnored
            cacheFile.delete();
        }
        if (coverBitmap != null && !coverBitmap.isRecycled()) {
            coverBitmap.recycle();
        }
        super.onDestroy();
    }
}
