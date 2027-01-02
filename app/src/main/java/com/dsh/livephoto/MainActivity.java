package com.dsh.livephoto;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements View.OnClickListener {

    private static final int REQ_VIDEO = 1001;
    private static final int REQ_IMAGE = 1002;
    private static final int REQ_PERM = 1003;
    private static final int REQ_ALL_FILES = 1004;
    private static final int REQ_PICK_LIVE = 1005;
    private static final int REQ_AUDIO = 1006;

    private static final int PREVIEW_MAX = 1200;
    private static final int COVER_MAX = 4096;
    private static final int THUMB_COUNT = 12;
    private static final int THUMB_SIDE = 200;

    private static final int FRAME_STEP_MS = 33;
    private static final int COARSE_STEP_MS = 1000;

    /** 0 = 跟随视频原分辨率 */
    /** 画质：原画质 = 与源视频同码率；低画质 = 约 50% 码率 */
    private static final String[] QUALITY_LABELS = {"原画质", "低画质 50%"};
    /** 封面：跟随视频；自定义封面时可保持其原分辨率 */
    private static final String[] COVER_MODE_LABELS = {"跟随视频", "保持原分辨率"};
    /** 音频：原声 / 静音 / 自定义音频文件 */
    private static final String[] AUDIO_LABELS = {"原声", "静音", "自定义(实验)"};
    /** 紧凑分段按钮标签，与 CLIP_LIMITS_MS 一一对应 */
    private static final String[] CLIP_SEG_LABELS = {"完整", "3 秒", "5 秒", "10 秒"};
    /** 下拉索引 0 = 自动检测；其余为强制指定 */
    private static final int[] FORMAT_MODES = {
            -2,
            MotionPhotoWriter.MODE_OPPO,
            MotionPhotoWriter.MODE_VIVO,
            MotionPhotoWriter.MODE_XIAOMI,
            MotionPhotoWriter.MODE_SAMSUNG,
            MotionPhotoWriter.MODE_HONOR,
            MotionPhotoWriter.MODE_GOOGLE,
            MotionPhotoWriter.MODE_GOOGLE,
            MotionPhotoWriter.MODE_GOOGLE
    };
    private static final String[] FORMAT_PICKS = {
            "自动检测（推荐）",
            "适配 OPPO · 一加 · 真我",
            "适配 vivo · iQOO",
            "适配 小米 · Redmi · POCO",
            "适配 三星 Galaxy",
            "适配 荣耀 · 华为（未真机测试）",
            "适配 谷歌 Pixel",
            "适配 索尼 Xperia",
            "适配 魅族（Google 标准·未验证）"
    };

    private static final String[] CLIP_LABELS = {
            "完整视频（默认）",
            "3 秒",
            "5 秒",
            "10 秒"
    };
    /** 与 CLIP_LABELS 一一对应的时长上限（毫秒，0 = 不限）。3/5/10 秒实际取 2.9/4.9/9.9 秒，留出容器误差余量 */
    private static final long[] CLIP_LIMITS_MS = {0L, 2900L, 4900L, 9900L};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    /** 更新检查单独一个线程，避免阻塞视频打开/预览 */
    private final ExecutorService netWorker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private LiquidBackdropView liquidBackdrop;
    private View topBar;
    private View bottomDock;
    private ScrollView mainScroll;
    private LiquidGlassFrame previewStage;
    private LiquidGlassFrame emptyBadge;
    private View emptyStage;
    private LiquidGlassLayout cardWorkbench;
    private LiquidGlassLayout cardSettings;
    private LiquidGlassLayout statusCard;

    private LiquidGlassButton tvInfo;
    private LiquidGlassButton tvPerm;
    private LiquidGlassButton tvCoverBadge;
    private LiquidGlassButton tvCropBanner;
    private TextView tvTime;
    private TextView tvTrimInfo;
    private TextView tvStatus;
    private ImageView ivPreview;
    private TextView tvPreviewHint;
    private ProgressBar pbProgress;
    private CropOverlayView cropOverlay;
    private TimelineView timeline;
    private LiquidGlassButton btnPickVideo;
    private LiquidGlassButton btnPickImage;
    private LiquidGlassButton btnUseFrame;
    private LiquidGlassButton btnGenerate;
    private LiquidGlassButton btnRotate;
    private LiquidGlassButton btnCrop;
    private LiquidGlassButton btnCropReset;
    private LiquidGlassButton btnPreview;
    private LiquidGlassButton btnPickLive;
    private android.widget.VideoView vvPreview;
    private LiquidSegmentedControl segQuality;
    private LiquidSegmentedControl segCover;
    private LiquidSegmentedControl segAudio;
    private View audioRowExtra;
    private LiquidGlassButton btnPickAudio;
    private LiquidGlassButton tvAudioInfo;
    private LiquidSegmentedControl segClip;
    private LiquidGlassButton tvBrand;
    private View rowFormat;
    private TextView tvFormatValue;
    private LiquidGlassButton btnMinus1s;
    private LiquidGlassButton btnMinusFrame;
    private LiquidGlassButton btnPlusFrame;
    private LiquidGlassButton btnPlus1s;
    private boolean previewPlaying = false;
    private File currentPreviewFile = null;
    private long previewTargetUs = -1L;

    private volatile FrameSource source;
    private Uri videoUri;
    private Bitmap previewBmp;
    private Bitmap coverBmp;
    private Bitmap coverOriginal;
    private boolean coverFromImage = false;
    private int manualRotation = 0;
    private boolean busy = false;
    private boolean previewBusy = false;
    private int previewSeq = 0;
    private boolean pendingGenerate = false;
    private boolean cropModeActive = false;
    private long coverTimeUs = 0L;
    private Uri lastUri;
    private Uri pendingVideoUri;
    /** 仅调试用：通过 intent extra 强制码率 */
    private long debugForceBitrate = 0L;
    private int debugMaxSide = 0;
    private String debugAudioPath;
    private boolean debugAutoExport;

    /** 0 = 原画质，1 = 低画质 */
    private int qualityMode = 0;
    /** 0 = 跟随视频，1 = 保持封面分辨率（仅自定义封面） */
    private int coverMode = 0;
    /** 0 = 原声，1 = 静音，2 = 自定义音频 */
    private int audioMode = 0;
    private Uri audioUri;
    private String audioName = "";
    private long audioDurationMs = 0L;
    private long audioStartMs = 0L;
    private long audioLenMs = 0L;
    private int clipMode = 0;
    private int formatMode = -1;
    private int formatPick = 0;

    private final Runnable previewTask = new Runnable() {
        @Override
        public void run() {
            requestPreview(false);
        }
    };

    private final Runnable exactTask = new Runnable() {
        @Override
        public void run() {
            requestPreview(true);
        }
    };

    private final Runnable coverTask = new Runnable() {
        @Override
        public void run() {
            captureCover(false);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("prefs", MODE_PRIVATE);

        liquidBackdrop = (LiquidBackdropView) findViewById(R.id.liquidBackdrop);
        topBar = findViewById(R.id.topBar);
        bottomDock = findViewById(R.id.bottomDock);
        mainScroll = (ScrollView) findViewById(R.id.mainScroll);
        previewStage = (LiquidGlassFrame) findViewById(R.id.previewStage);
        emptyBadge = (LiquidGlassFrame) findViewById(R.id.emptyBadge);
        emptyStage = findViewById(R.id.emptyStage);
        cardWorkbench = (LiquidGlassLayout) findViewById(R.id.cardWorkbench);
        cardSettings = (LiquidGlassLayout) findViewById(R.id.cardSettings);
        statusCard = (LiquidGlassLayout) findViewById(R.id.statusCard);

        tvInfo = (LiquidGlassButton) findViewById(R.id.tvInfo);
        tvPerm = (LiquidGlassButton) findViewById(R.id.tvPerm);
        tvCoverBadge = (LiquidGlassButton) findViewById(R.id.tvCoverBadge);
        tvCropBanner = (LiquidGlassButton) findViewById(R.id.tvCropBanner);
        tvTime = (TextView) findViewById(R.id.tvTime);
        tvTrimInfo = (TextView) findViewById(R.id.tvTrimInfo);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        ivPreview = (ImageView) findViewById(R.id.ivPreview);
        tvPreviewHint = (TextView) findViewById(R.id.tvPreviewHint);
        pbProgress = (ProgressBar) findViewById(R.id.pbProgress);
        cropOverlay = (CropOverlayView) findViewById(R.id.cropOverlay);
        timeline = (TimelineView) findViewById(R.id.timeline);
        btnPickVideo = (LiquidGlassButton) findViewById(R.id.btnPickVideo);
        btnPickImage = (LiquidGlassButton) findViewById(R.id.btnPickImage);
        btnUseFrame = (LiquidGlassButton) findViewById(R.id.btnUseFrame);
        btnGenerate = (LiquidGlassButton) findViewById(R.id.btnGenerate);
        btnRotate = (LiquidGlassButton) findViewById(R.id.btnRotate);
        btnCrop = (LiquidGlassButton) findViewById(R.id.btnCrop);
        btnCropReset = (LiquidGlassButton) findViewById(R.id.btnCropReset);
        btnPreview = (LiquidGlassButton) findViewById(R.id.btnPreview);
        btnPickLive = (LiquidGlassButton) findViewById(R.id.btnPickLive);
        vvPreview = (android.widget.VideoView) findViewById(R.id.vvPreview);
        segQuality = (LiquidSegmentedControl) findViewById(R.id.segQuality);
        segCover = (LiquidSegmentedControl) findViewById(R.id.segCover);
        segAudio = (LiquidSegmentedControl) findViewById(R.id.segAudio);
        audioRowExtra = findViewById(R.id.audioRowExtra);
        btnPickAudio = (LiquidGlassButton) findViewById(R.id.btnPickAudio);
        tvAudioInfo = (LiquidGlassButton) findViewById(R.id.tvAudioInfo);
        segClip = (LiquidSegmentedControl) findViewById(R.id.segClip);
        tvBrand = (LiquidGlassButton) findViewById(R.id.tvBrand);
        rowFormat = findViewById(R.id.rowFormat);
        tvFormatValue = (TextView) findViewById(R.id.tvFormatValue);
        btnMinus1s = (LiquidGlassButton) findViewById(R.id.btnMinus1s);
        btnMinusFrame = (LiquidGlassButton) findViewById(R.id.btnMinusFrame);
        btnPlusFrame = (LiquidGlassButton) findViewById(R.id.btnPlusFrame);
        btnPlus1s = (LiquidGlassButton) findViewById(R.id.btnPlus1s);

        applyLiquidStylesAndIcons();
        applyWindowInsets();
        hookScrollGlassRefresh();

        emptyStage.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickVideo();
            }
        });
        rowFormat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!busy) {
                    showFormatPickerDialog();
                }
            }
        });
        tvAudioInfo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy) {
                    return;
                }
                if (audioUri != null) {
                    showAudioTrimDialog();
                } else {
                    pickAudio();
                }
            }
        });

        btnPickVideo.setOnClickListener(this);
        btnPickImage.setOnClickListener(this);
        btnUseFrame.setOnClickListener(this);
        btnGenerate.setOnClickListener(this);
        btnGenerate.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                checkUpdateManually();
                return true;
            }
        });
        btnRotate.setOnClickListener(this);
        btnCrop.setOnClickListener(this);
        btnCropReset.setOnClickListener(this);
        btnPreview.setOnClickListener(this);
        btnPickLive.setOnClickListener(this);

        btnMinus1s.setOnClickListener(this);
        btnMinusFrame.setOnClickListener(this);
        btnPlusFrame.setOnClickListener(this);
        btnPlus1s.setOnClickListener(this);
        attachHoldToStep(btnMinus1s, -COARSE_STEP_MS);
        attachHoldToStep(btnMinusFrame, -FRAME_STEP_MS);
        attachHoldToStep(btnPlusFrame, FRAME_STEP_MS);
        attachHoldToStep(btnPlus1s, COARSE_STEP_MS);

        tvCoverBadge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy) {
                    return;
                }
                if (coverBmp != null) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    showPreviewCopy(coverBmp);
                    toast("已显示锁定封面（长按可取消锁定）");
                }
            }
        });
        tvCoverBadge.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (busy || (coverBmp == null && !coverFromImage)) {
                    return false;
                }
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                unlockCover();
                return true;
            }
        });
        tvPerm.setOnClickListener(this);

        cropOverlay.setListener(new CropOverlayView.OnCropListener() {
            @Override
            public void onCropSelected(int left, int top, int width, int height) {
                applyCrop(left, top, width, height);
            }
        });

        timeline.setListener(new TimelineView.Listener() {
            @Override
            public void onTrimChanged(long startMs, long endMs) {
                refreshTimeLabels();
            }

            @Override
            public void onPlayheadChanged(long ms) {
                previewTargetUs = ms * 1000L;
                refreshTimeLabels();
                ui.removeCallbacks(previewTask);
                // 拖动过程中用关键帧快速出图，停手后再补一帧精确画面
                ui.postDelayed(previewTask, 50);
                ui.removeCallbacks(exactTask);
                ui.postDelayed(exactTask, 420);
            }

            @Override
            public void onCoverChanged(long ms) {
                coverTimeUs = ms * 1000L;
                coverFromImage = false;
                updateCoverBadge();
                ui.removeCallbacks(coverTask);
                ui.postDelayed(coverTask, 450);
            }

            @Override
            public void onTrimPreview(long ms) {
                previewTargetUs = ms * 1000L;
                ui.removeCallbacks(previewTask);
                ui.postDelayed(previewTask, 50);
                ui.removeCallbacks(exactTask);
                ui.postDelayed(exactTask, 380);
            }
        });

        // 读取上次的设置
        qualityMode = clampInt(prefs.getInt("quality_mode", 0), 0, QUALITY_LABELS.length - 1);
        coverMode = clampInt(prefs.getInt("cover_mode", 0), 0, COVER_MODE_LABELS.length - 1);
        audioMode = clampInt(prefs.getInt("audio_mode", 0), 0, AUDIO_LABELS.length - 1);
        clipMode = clampInt(prefs.getInt("clip_mode", 0), 0, CLIP_LABELS.length - 1);
        formatPick = clampInt(prefs.getInt("format_pick", 0), 0, FORMAT_PICKS.length - 1);
        formatMode = (formatPick <= 0) ? detectBrandFormat() : FORMAT_MODES[formatPick];

        setupInlineSettings();
        setBusy(false);
        refreshPermBanner();
        maybeAskAllFilesPermission();
        checkUpdateOnStart();
        handleIntent(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermBanner();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null) {
            debugForceBitrate = intent.getLongExtra("forceBitrate", 0L);
            debugMaxSide = intent.getIntExtra("maxSide", 0);
            debugAudioPath = intent.getStringExtra("audioPath");
            debugAutoExport = intent.getBooleanExtra("autoExport", false);
            android.util.Log.i("LPS", "forceBitrate=" + debugForceBitrate);
        }
        android.util.Log.i("LPS", "handleIntent action=" + (intent == null ? "null" : intent.getAction()) + " data=" + (intent == null ? "null" : String.valueOf(intent.getData())));
        if (intent == null) {
            return;
        }
        Uri uri = null;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Object extra = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (extra instanceof Uri) {
                uri = (Uri) extra;
            }
        } else if (Intent.ACTION_VIEW.equals(action)) {
            uri = intent.getData();
        }
        if (uri != null) {
            onVideoPicked(uri);
        }
    }

    @Override
    public void onBackPressed() {
        if (cropModeActive) {
            clearCropMode();
            postStatus("已取消框选。");
            return;
        }
        if (previewPlaying) {
            stopVideoPreview("已停止预览。");
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        try {
            if (vvPreview != null) {
                vvPreview.stopPlayback();
            }
        } catch (Throwable ignored) {
        }
        final FrameSource fs = source;
        source = null;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                if (fs != null) {
                    fs.close();
                }
            }
        });
        worker.shutdown();
        netWorker.shutdownNow();
        recycleQuietly(previewBmp);
        previewBmp = null;
        if (coverBmp != coverOriginal) {
            recycleQuietly(coverBmp);
        }
        coverBmp = null;
        recycleQuietly(coverOriginal);
        coverOriginal = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------ 权限

    private boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) {
            return true;
        }
        try {
            return Environment.isExternalStorageManager();
        } catch (Throwable t) {
            return true;
        }
    }

    private void refreshPermBanner() {
        if (Build.VERSION.SDK_INT < 30) {
            tvPerm.setVisibility(View.GONE);
            return;
        }
        boolean ok = hasAllFilesAccess();
        tvPerm.setVisibility(ok ? View.GONE : View.VISIBLE);
    }

    private void maybeAskAllFilesPermission() {
        if (Build.VERSION.SDK_INT < 30 || hasAllFilesAccess()) {
            return;
        }
        if (prefs.getBoolean("asked_all_files", false)) {
            return;
        }
        prefs.edit().putBoolean("asked_all_files", true).apply();
        try {
            new AlertDialog.Builder(this)
                    .setTitle("授予“所有文件访问”权限？")
                    .setMessage("授予后可以更稳定地读取任意目录的视频、并把实况照片直接写入相册目录。"
                            + "不授予也能通过系统相册接口正常保存。")
                    .setPositiveButton("去授权", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            requestAllFilesAccess();
                        }
                    })
                    .setNegativeButton("以后再说", null)
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQ_ALL_FILES);
        } catch (Throwable t) {
            try {
                startActivityForResult(
                        new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), REQ_ALL_FILES);
            } catch (Throwable t2) {
                toast("无法打开权限设置页，请到系统设置里手动授权");
            }
        }
    }

    // ------------------------------------------------------------ 设置弹窗

    /** 当前预设的视频时长上限（毫秒，0 = 不限） */
    private long clipLimitMs() {
        if (clipMode <= 0 || clipMode >= CLIP_LIMITS_MS.length) {
            return 0L;
        }
        return CLIP_LIMITS_MS[clipMode];
    }

    /** 源视频码率（KEY_BIT_RATE 缺失时用文件大小/时长估算） */
    private long estimateSourceBitrate(FrameSource fs) {
        if (fs == null) {
            return 0L;
        }
        if (fs.bitrate > 0) {
            return fs.bitrate;
        }
        if (fs.sizeBytes > 0 && fs.durationMs > 0) {
            return fs.sizeBytes * 8L * 1000L / Math.max(1L, fs.durationMs);
        }
        return 0L;
    }


    /** 应用预设：限制时间轴可拉长上限；选 3/5/10 秒时把区间直接设成该长度 */
    private void applyClipPreset(boolean resetLength) {
        long limit = clipLimitMs();
        android.util.Log.i("LPS", "applyClipPreset clipMode=" + clipMode + " limit=" + limit);
        if (timeline != null) {
            timeline.setMaxTrimLength(limit);
            if (limit > 0 && resetLength) {
                timeline.setTrimLength(limit);
            }
        }
        refreshTimeLabels();
    }


    /** 内联的导出设置：Liquid Glass 分段控件 + 格式弹窗 + 持久化 */
    private void setupInlineSettings() {
        segClip.setItems(CLIP_SEG_LABELS);
        segClip.setSelectedIndex(clampInt(clipMode, 0, CLIP_LIMITS_MS.length - 1), false);
        segClip.setOnSegmentSelectedListener(new LiquidSegmentedControl.OnSegmentSelectedListener() {
            @Override
            public void onSegmentSelected(int index) {
                clipMode = clampInt(index, 0, CLIP_LIMITS_MS.length - 1);
                saveSettings();
                applyClipPreset(true);
            }
        });

        segQuality.setItems(QUALITY_LABELS);
        segQuality.setSelectedIndex(clampInt(qualityMode, 0, QUALITY_LABELS.length - 1), false);
        segQuality.setOnSegmentSelectedListener(new LiquidSegmentedControl.OnSegmentSelectedListener() {
            @Override
            public void onSegmentSelected(int index) {
                qualityMode = clampInt(index, 0, QUALITY_LABELS.length - 1);
                saveSettings();
            }
        });

        segCover.setItems(COVER_MODE_LABELS);
        segCover.setSelectedIndex(clampInt(coverMode, 0, COVER_MODE_LABELS.length - 1), false);
        segCover.setOnSegmentSelectedListener(new LiquidSegmentedControl.OnSegmentSelectedListener() {
            @Override
            public void onSegmentSelected(int index) {
                coverMode = clampInt(index, 0, COVER_MODE_LABELS.length - 1);
                saveSettings();
            }
        });
        segCover.setOnDisabledTapListener(new LiquidSegmentedControl.OnDisabledTapListener() {
            @Override
            public void onDisabledTap(int index) {
                toast("请先上传本地封面图，才能保持封面原分辨率");
            }
        });

        segAudio.setItems(AUDIO_LABELS);
        segAudio.setSelectedIndex(clampInt(audioMode, 0, AUDIO_LABELS.length - 1), false);
        segAudio.setOnSegmentSelectedListener(new LiquidSegmentedControl.OnSegmentSelectedListener() {
            @Override
            public void onSegmentSelected(int index) {
                audioMode = clampInt(index, 0, AUDIO_LABELS.length - 1);
                saveSettings();
                updateAudioUi();
            }
        });
        btnPickAudio.setOnClickListener(this);
        updateAudioUi();
        updateBrandLabel();
    }

    private void showFormatPickerDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setDimAmount(0.48f);
        }

        final float d = getResources().getDisplayMetrics().density;
        final int pad = Math.round(18 * d);

        LiquidGlassLayout card = new LiquidGlassLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLiquidStyle(LiquidGlassHelper.Style.DIALOG_CARD, 26f);
        card.setPadding(pad, pad, pad, Math.round(14 * d));
        if (Build.VERSION.SDK_INT >= 21) {
            card.setElevation(18 * d);
        }

        TextView title = new TextView(this);
        title.setText(R.string.format_dialog_title);
        title.setTextColor(0xFF0E1525);
        title.setTextSize(17f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(Math.round(4 * d), 0, Math.round(4 * d), Math.round(12 * d));
        card.addView(title);

        ScrollView scroller = new ScrollView(this);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setVerticalFadingEdgeEnabled(true);
        scroller.setFadingEdgeLength(Math.round(12 * d));

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(list);

        int maxListH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.54f);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Clamp height on smaller screens so cancel pill stays visible
        int estimatedH = FORMAT_PICKS.length * Math.round(52 * d);
        if (estimatedH > maxListH) {
            scrollLp.height = maxListH;
        }
        card.addView(scroller, scrollLp);

        int current = clampInt(formatPick, 0, FORMAT_PICKS.length - 1);
        for (int i = 0; i < FORMAT_PICKS.length; i++) {
            final int index = i;
            boolean selected = (i == current);

            LiquidGlassLayout row = new LiquidGlassLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setLiquidStyle(selected
                    ? LiquidGlassHelper.Style.DIALOG_ROW_SELECTED
                    : LiquidGlassHelper.Style.DIALOG_ROW, 16f);
            row.setPadding(Math.round(14 * d), Math.round(9 * d), Math.round(12 * d), Math.round(9 * d));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = Math.round(6 * d);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

            TextView label = new TextView(this);
            label.setText(FORMAT_PICKS[i]);
            label.setTextSize(13.5f);
            label.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
            label.setTextColor(selected ? 0xFF007AFF : 0xFF0E1525);
            textCol.addView(label);

            String sub = formatSubNote(i);
            if (sub != null) {
                TextView subTv = new TextView(this);
                subTv.setText(sub);
                subTv.setTextSize(10.5f);
                subTv.setTextColor((i == 5 || i == 8) ? 0xFF9A5700 : 0xFF5D6B82);
                subTv.setPadding(0, Math.round(2 * d), 0, 0);
                textCol.addView(subTv);
            }
            row.addView(textCol, colLp);

            if (selected) {
                ImageView check = new ImageView(this);
                Drawable cd = getResources().getDrawable(R.drawable.ic_check);
                if (cd != null) {
                    cd = cd.mutate();
                    cd.setColorFilter(0xFF007AFF, PorterDuff.Mode.SRC_IN);
                    check.setImageDrawable(cd);
                }
                int sz = Math.round(18 * d);
                LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(sz, sz);
                checkLp.leftMargin = Math.round(8 * d);
                row.addView(check, checkLp);
            }

            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    formatPick = clampInt(index, 0, FORMAT_PICKS.length - 1);
                    formatMode = (formatPick <= 0) ? detectBrandFormat() : FORMAT_MODES[formatPick];
                    prefs.edit().putInt("format_pick", formatPick).apply();
                    updateBrandLabel();
                    dialog.dismiss();
                    if (formatMode < 0) {
                        toast("该品牌暂未适配");
                    } else if (formatPick > 0) {
                        toast("已切换为手动：" + FORMAT_PICKS[formatPick]);
                    }
                }
            });
            list.addView(row, rowLp);
        }

        LiquidGlassButton btnCancel = new LiquidGlassButton(this);
        btnCancel.setText("取消");
        btnCancel.setTextSize(14f);
        btnCancel.setTextColor(0xFF0E1525);
        btnCancel.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44 * d));
        cancelLp.topMargin = Math.round(6 * d);
        card.addView(btnCancel, cancelLp);

        dialog.setContentView(card);
        if (win != null) {
            int dialogW = Math.round(getResources().getDisplayMetrics().widthPixels * 0.88f);
            win.setLayout(dialogW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private static String formatSubNote(int index) {
        switch (index) {
            case 0:
                return "根据本机品牌自动匹配，省心首选";
            case 1:
                return "OLive 封装 · 实拍样本已验证";
            case 2:
                return "vivo uuid 尾盒 · 实拍样本已验证";
            case 3:
                return "Motion Photo + MPF · 实拍样本已验证";
            case 4:
                return "SEF 尾块 · 兼容 Samsung 相册";
            case 5:
                return "LIVE_ 尾标 · 结构复刻，未真机测试";
            case 6:
            case 7:
                return "Google Motion Photo 1.0 标准";
            case 8:
                return "按 Google 标准尝试，暂无真机验证";
            default:
                return null;
        }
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
        final View root = findViewById(R.id.rootMain);
        final float d = getResources().getDisplayMetrics().density;
        final int baseTop = Math.round(8 * d);
        final int baseDockBot = Math.round(14 * d);
        final int baseScrollBot = Math.round(98 * d);
        if (Build.VERSION.SDK_INT >= 20 && root != null) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int st = insets.getSystemWindowInsetTop();
                    int sb = insets.getSystemWindowInsetBottom();
                    if (topBar != null) {
                        topBar.setPadding(topBar.getPaddingLeft(), st + baseTop,
                                topBar.getPaddingRight(), topBar.getPaddingBottom());
                    }
                    if (bottomDock != null) {
                        bottomDock.setPadding(bottomDock.getPaddingLeft(), bottomDock.getPaddingTop(),
                                bottomDock.getPaddingRight(), sb + baseDockBot);
                    }
                    if (mainScroll != null) {
                        mainScroll.setPadding(mainScroll.getPaddingLeft(), mainScroll.getPaddingTop(),
                                mainScroll.getPaddingRight(), sb + baseScrollBot);
                    }
                    return insets;
                }
            });
        }
    }

    private void hookScrollGlassRefresh() {
        if (mainScroll == null) {
            return;
        }
        mainScroll.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                if (cardWorkbench != null) {
                    cardWorkbench.invalidate();
                }
                if (cardSettings != null) {
                    cardSettings.invalidate();
                }
                if (statusCard != null && statusCard.getVisibility() == View.VISIBLE) {
                    statusCard.invalidate();
                }
            }
        });
    }

    private void applyLiquidStylesAndIcons() {
        int ink = 0xFF0E1525;
        int white = 0xFFFFFFFF;
        int amber = 0xFF9A5700;
        int brand = 0xFF007AFF;

        previewStage.setLiquidStyle(LiquidGlassHelper.Style.PREVIEW_FRAME, 24f);
        emptyBadge.setLiquidStyle(LiquidGlassHelper.Style.PILL_DARK, 999f);
        cardWorkbench.setLiquidStyle(LiquidGlassHelper.Style.CARD, 24f);
        cardSettings.setLiquidStyle(LiquidGlassHelper.Style.CARD, 24f);
        statusCard.setLiquidStyle(LiquidGlassHelper.Style.CARD, 18f);

        btnPickLive.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnPickLive.setIcon(R.drawable.ic_live_photo, 15, ink);

        btnPickVideo.setLiquidStyle(LiquidGlassHelper.Style.PILL_PRIMARY);
        btnPickVideo.setIcon(R.drawable.ic_video, 15, white);

        tvPerm.setLiquidStyle(LiquidGlassHelper.Style.PILL_AMBER);
        tvPerm.setCornerRadiusDp(16f);
        tvPerm.setAllowMultiline(true);
        tvPerm.setIcon(R.drawable.ic_warning, 15, amber);

        tvCoverBadge.setLiquidStyle(LiquidGlassHelper.Style.PILL_DARK);
        tvInfo.setLiquidStyle(LiquidGlassHelper.Style.PILL_DARK);
        tvCropBanner.setLiquidStyle(LiquidGlassHelper.Style.PILL_DARK);

        btnPreview.setLiquidStyle(LiquidGlassHelper.Style.PILL_DARK);
        btnPreview.setIcon(R.drawable.ic_play, 13, white);

        btnMinus1s.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnMinusFrame.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnPlusFrame.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnPlus1s.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);

        btnUseFrame.setLiquidStyle(LiquidGlassHelper.Style.PILL_ACCENT);
        btnUseFrame.setIcon(R.drawable.ic_pin_frame, 15, white);

        btnPickImage.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnPickImage.setIcon(R.drawable.ic_image, 15, ink);

        btnRotate.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnRotate.setIcon(R.drawable.ic_rotate, 14, ink);

        btnCrop.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnCrop.setIcon(R.drawable.ic_crop, 14, ink);

        btnCropReset.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnCropReset.setIcon(R.drawable.ic_reset, 14, ink);

        tvAudioInfo.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        tvAudioInfo.setCornerRadiusDp(14f);
        tvAudioInfo.setIcon(R.drawable.ic_audio, 14, brand);
        btnPickAudio.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);

        tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        tvBrand.setCornerRadiusDp(14f);
        tvBrand.setAllowMultiline(true);

        btnGenerate.setLiquidStyle(LiquidGlassHelper.Style.PILL_PRIMARY);
        btnGenerate.setIcon(R.drawable.ic_live_photo, 18, white);
    }

    private void updateCoverBadge() {
        if (tvCoverBadge == null) {
            return;
        }
        if (source == null && !coverFromImage) {
            tvCoverBadge.setVisibility(View.GONE);
            return;
        }
        tvCoverBadge.setVisibility(View.VISIBLE);
        String rot = manualRotation != 0 ? " · " + manualRotation + "°" : "";
        if (coverFromImage) {
            tvCoverBadge.setText("自定义封面图" + rot);
            tvCoverBadge.setIcon(R.drawable.ic_image, 12, 0xFFFF6B8A);
        } else if (coverBmp != null) {
            tvCoverBadge.setText("已锁定 · " + formatTime(coverTimeUs / 1000L) + rot);
            tvCoverBadge.setIcon(R.drawable.ic_pin_frame, 12, 0xFFFF4D73);
        } else {
            tvCoverBadge.setText("当前帧" + rot);
            tvCoverBadge.setIcon(R.drawable.ic_pin_frame, 12, 0xCCFFFFFF);
        }
    }

    private void unlockCover() {
        clearCropMode();
        if (coverBmp != coverOriginal) {
            recycleQuietly(coverBmp);
        }
        coverBmp = null;
        recycleQuietly(coverOriginal);
        coverOriginal = null;
        coverFromImage = false;
        coverTimeUs = 0L;
        timeline.setCover(-1);
        cropOverlay.setBitmapSize(0, 0);
        updateAudioUi();
        updateCoverBadge();
        setBusy(busy);
        if (source != null) {
            previewTargetUs = currentTimeUs();
            requestPreview(true);
        }
        toast("已取消锁定，封面将跟随当前帧");
    }

    /** 长按连续微调（首延迟 360ms，每 95ms 步进一次） */
    private void attachHoldToStep(final View btn, final long deltaMs) {
        final Runnable repeater = new Runnable() {
            @Override
            public void run() {
                if (busy || source == null || !btn.isPressed()) {
                    return;
                }
                btn.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                step(deltaMs);
                ui.postDelayed(this, 95L);
            }
        };
        btn.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    ui.removeCallbacks(repeater);
                    ui.postDelayed(repeater, 360L);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    ui.removeCallbacks(repeater);
                }
                return false;
            }
        });
    }

    /** 自定义音频相关控件的显示状态 */
    private void updateAudioUi() {
        boolean custom = audioMode == 2;
        if (audioRowExtra != null) {
            audioRowExtra.setVisibility(custom ? View.VISIBLE : View.GONE);
        }
        if (custom) {
            if (audioUri == null) {
                tvAudioInfo.setText("未选音频，点右侧「选音频」");
            } else {
                tvAudioInfo.setText(audioName + " · " + formatTime(audioStartMs)
                        + " 起 " + formatTime(audioLenMs) + "（点此重裁）");
            }
        }
        // 只有自定义封面时才允许「保持原分辨率」
        if (segCover != null) {
            segCover.setItemEnabled(1, coverFromImage);
            if (!coverFromImage && coverMode != 0) {
                coverMode = 0;
                segCover.setSelectedIndex(0, true);
            }
        }
    }

    private void saveSettings() {
        prefs.edit()
                .putInt("quality_mode", qualityMode)
                .putInt("cover_mode", coverMode)
                .putInt("audio_mode", audioMode)
                .putInt("clip_mode", clipMode)
                .putInt("format_mode", formatMode)
                .apply();
    }

    /** 自动检测品牌 → 对应输出格式；未适配返回 -1 */
    private int detectBrandFormat() {
        String maker = safe(Build.MANUFACTURER).toLowerCase(Locale.US);
        String brand = safe(Build.BRAND).toLowerCase(Locale.US);
        String model = safe(Build.MODEL).toLowerCase(Locale.US);
        String all = maker + " " + brand + " " + model;

        // 步步高系：OPPO / 一加 / realme
        if (all.contains("oppo") || all.contains("oneplus") || all.contains("realme")
                || all.contains("oplus")) {
            return MotionPhotoWriter.MODE_OPPO;
        }
        // vivo / iQOO
        if (all.contains("vivo") || all.contains("iqoo")) {
            return MotionPhotoWriter.MODE_VIVO;
        }
        // 小米系：小米 / Redmi / POCO / 黑鲨
        if (all.contains("xiaomi") || all.contains("redmi") || all.contains("poco")
                || all.contains("blackshark")) {
            return MotionPhotoWriter.MODE_XIAOMI;
        }
        // 三星
        if (all.contains("samsung") || all.contains("galaxy")) {
            return MotionPhotoWriter.MODE_SAMSUNG;
        }
        // 荣耀 / 华为（同一套 LIVE_ 60 字节尾标）
        if (all.contains("huawei") || all.contains("honor")) {
            return MotionPhotoWriter.MODE_HONOR;
        }
        // 谷歌 Pixel / 索尼 Xperia / 魅族 → Google Motion Photo 1.0（努比亚/红魔暂无证据，不支持）
        if (all.contains("google") || all.contains("pixel")
                || all.contains("sony") || all.contains("xperia")
                || all.contains("meizu")
                || all.contains("flyme")) {
            return MotionPhotoWriter.MODE_GOOGLE;
        }
        return -1;
    }

    /** 顶部提示当前检测到的品牌与自动匹配的格式 */
    private void updateBrandLabel() {
        if (tvFormatValue != null) {
            tvFormatValue.setText(FORMAT_PICKS[clampInt(formatPick, 0, FORMAT_PICKS.length - 1)]);
        }
        if (tvBrand == null) {
            return;
        }
        String device = safe(Build.MANUFACTURER) + " " + safe(Build.MODEL);
        if (formatMode < 0) {
            tvBrand.setText("检测到 " + device + " → 该品牌暂未适配");
            tvBrand.setTextColor(0xFF9A5700);
            tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_AMBER);
            tvBrand.setCornerRadiusDp(14f);
            tvBrand.setIcon(R.drawable.ic_warning, 14, 0xFF9A5700);
        } else if (formatPick > 0) {
            tvBrand.setText("手动指定「" + FORMAT_PICKS[formatPick] + "」（本机：" + device + "）");
            tvBrand.setTextColor(0xFF0E1525);
            tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
            tvBrand.setCornerRadiusDp(14f);
            tvBrand.setIcon(R.drawable.ic_check, 13, 0xFF007AFF);
        } else if (formatMode == MotionPhotoWriter.MODE_HONOR) {
            tvBrand.setText("检测到 " + device + " → 荣耀 · 华为格式（未真机测试）");
            tvBrand.setTextColor(0xFF9A5700);
            tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_AMBER);
            tvBrand.setCornerRadiusDp(14f);
            tvBrand.setIcon(R.drawable.ic_warning, 14, 0xFF9A5700);
        } else if (formatMode == MotionPhotoWriter.MODE_GOOGLE) {
            tvBrand.setText("检测到 " + device + " → 按 Google 标准尝试（该品牌暂无公开格式）");
            tvBrand.setTextColor(0xFF9A5700);
            tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_AMBER);
            tvBrand.setCornerRadiusDp(14f);
            tvBrand.setIcon(R.drawable.ic_warning, 14, 0xFF9A5700);
        } else {
            tvBrand.setText("检测到 " + device + " → 自动适配「" + formatFamily(formatMode) + "」");
            tvBrand.setTextColor(0xFF0E1525);
            tvBrand.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
            tvBrand.setCornerRadiusDp(14f);
            tvBrand.setIcon(R.drawable.ic_check, 13, 0xFF007AFF);
        }
    }

    private static String formatFamily(int mode) {
        if (mode == MotionPhotoWriter.MODE_VIVO) {
            return "vivo · iQOO";
        }
        if (mode == MotionPhotoWriter.MODE_XIAOMI) {
            return "小米 · Redmi · POCO";
        }
        if (mode == MotionPhotoWriter.MODE_SAMSUNG) {
            return "三星 Galaxy";
        }
        if (mode == MotionPhotoWriter.MODE_HONOR) {
            return "荣耀 · 华为";
        }
        if (mode == MotionPhotoWriter.MODE_GOOGLE) {
            return "谷歌 · 索尼 · 魅族（Google 标准）";
        }
        return "OPPO · 一加 · 真我";
    }
    // ------------------------------------------------------------ 点击事件

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.btnPickAudio) {
            pickAudio();
        } else if (id == R.id.btnPickVideo) {
            pickVideo();
        } else if (id == R.id.btnPickImage) {
            pickImage();
        } else if (id == R.id.btnUseFrame) {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            captureCover(true);
        } else if (id == R.id.btnGenerate) {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            startGenerate();
        } else if (id == R.id.btnRotate) {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            rotateCover();
        } else if (id == R.id.btnCrop) {
            toggleCrop();
        } else if (id == R.id.btnCropReset) {
            resetCrop();
        } else if (id == R.id.btnPickLive) {
            openLivePicker();
        } else if (id == R.id.btnPreview) {
            playPreview();
        } else if (id == R.id.tvPerm) {
            requestAllFilesAccess();
        } else if (id == R.id.btnMinus1s) {
            step(-COARSE_STEP_MS);
        } else if (id == R.id.btnMinusFrame) {
            step(-FRAME_STEP_MS);
        } else if (id == R.id.btnPlusFrame) {
            step(FRAME_STEP_MS);
        } else if (id == R.id.btnPlus1s) {
            step(COARSE_STEP_MS);
        }
    }

    private void pickVideo() {
        // 优先拉起「相册」：GET_CONTENT 在国产 ROM 上就是相册/媒体选择器
        Intent gallery = new Intent(Intent.ACTION_GET_CONTENT);
        gallery.setType("video/*");
        gallery.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(gallery, REQ_VIDEO);
            return;
        } catch (Throwable ignored) {
        }
        // 再试系统媒体库选择
        try {
            Intent pick = new Intent(Intent.ACTION_PICK,
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
            pick.setType("video/*");
            startActivityForResult(pick, REQ_VIDEO);
            return;
        } catch (Throwable ignored) {
        }
        // 最后退回文件选择器
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        try {
            startActivityForResult(intent, REQ_VIDEO);
        } catch (ActivityNotFoundException e) {
            toast("没有找到可用的视频选择器");
        }
    }

    private void pickImage() {
        // 优先拉起「相册」选封面
        Intent gallery = new Intent(Intent.ACTION_GET_CONTENT);
        gallery.setType("image/*");
        gallery.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(gallery, REQ_IMAGE);
            return;
        } catch (Throwable ignored) {
        }
        // 再试系统媒体库
        try {
            Intent pick = new Intent(Intent.ACTION_PICK,
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            pick.setType("image/*");
            startActivityForResult(pick, REQ_IMAGE);
            return;
        } catch (Throwable ignored) {
        }
        // 最后退回文件选择器
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_IMAGE);
        } catch (ActivityNotFoundException e) {
            toast("没有找到可用的图片选择器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ALL_FILES) {
            refreshPermBanner();
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        if (requestCode == REQ_VIDEO) {
            onVideoPicked(uri);
        } else if (requestCode == REQ_IMAGE) {
            onImagePicked(uri);
        } else if (requestCode == REQ_PICK_LIVE) {
            openSplit(uri);
        } else if (requestCode == REQ_AUDIO) {
            onAudioPicked(uri);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERM) {
            return;
        }
        boolean granted = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            if (pendingGenerate) {
                pendingGenerate = false;
                startGenerate();
            }
        } else {
            pendingGenerate = false;
            postStatus("没有存储权限，无法保存到相册。请在系统设置中授权后再试。");
        }
    }

    // ------------------------------------------------------------ 视频 / 封面

    /** 打开视频；若 Uri 打不开（权限/特殊 provider），复制到缓存后重试 */
    private FrameSource openSourceWithFallback(Uri uri, String name) throws java.io.IOException {
        android.util.Log.i("LPS", "openSourceWithFallback uri=" + uri);
        try {
            FrameSource fs = new FrameSource(uri);
            fs.displayName = name;
            fs.open(this);
            return fs;
        } catch (java.io.IOException first) {
            File cache = copyUriToCache(uri);
            android.util.Log.i("LPS", "fallback copy to cache");
            FrameSource fs = new FrameSource(Uri.fromFile(cache));
            fs.displayName = name;
            fs.open(this);
            return fs;
        }
    }

    private File copyUriToCache(Uri uri) throws java.io.IOException {
        java.io.InputStream in = null;
        java.io.OutputStream out = null;
        try {
            in = IoUtil.openRead(this, uri);
            if (in == null) {
                throw new java.io.IOException("无法读取该视频");
            }
            File f = new File(getCacheDir(), "src_" + System.currentTimeMillis() + ".mp4");
            out = new java.io.FileOutputStream(f);
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
            return f;
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private void onVideoPicked(final Uri uri) {
        android.util.Log.i("LPS", "onVideoPicked uri=" + uri + " busy=" + busy);
        if (previewPlaying) {
            stopVideoPreview(null);
        }
        if (busy) {
            // 忙的时候先记下来，空闲后自动接着加载，避免"选了没反应"
            pendingVideoUri = uri;
            toast("正在处理，稍后自动载入");
            return;
        }
        pendingVideoUri = null;
        final String name = queryDisplayName(uri);
        setBusy(true);
        postStatus("正在读取视频信息…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                FrameSource fs = null;
                try {
                    long t0 = System.currentTimeMillis();
                    android.util.Log.i("LPS", "worker start openSourceWithFallback");
                    fs = openSourceWithFallback(uri, name);
                    long t1 = System.currentTimeMillis();
                    final FrameSource opened = fs;
                    android.util.Log.i("LPS", "open=" + (t1 - t0) + "ms "
                            + opened.width + "x" + opened.height + " codec=" + opened.codecMime);
                    // 先把元数据与首帧贴出去，用户立刻能看到画面
                    final Bitmap first = opened.frameAt(0, false, PREVIEW_MAX);
                    long t2 = System.currentTimeMillis();
                    android.util.Log.i("LPS", "first=" + (t2 - t1) + "ms");
                    final FrameSource old = source;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            source = opened;
                            videoUri = uri;
                            manualRotation = 0;
                            coverFromImage = false;
                            coverTimeUs = 0L;
                            clearCropMode();
                            recycleQuietly(coverBmp);
                            coverBmp = null;
                            recycleQuietly(coverOriginal);
                            coverOriginal = null;
                            cropOverlay.setBitmapSize(0, 0);
                            timeline.setVideoDuration(opened.durationMs);
                            applyClipPreset(true);
                            timeline.setPlayhead(0);
                            timeline.setCover(-1);
                            tvInfo.setText(buildInfoText(opened, name));
                            tvInfo.setVisibility(View.VISIBLE);
                            btnPreview.setVisibility(View.VISIBLE);
                            updateCoverBadge();
                            refreshTimeLabels();
                            if (first != null) {
                                showPreview(first);
                            } else {
                                emptyStage.setVisibility(View.VISIBLE);
                                tvPreviewHint.setText("该视频首帧无法解码");
                            }
                            postStatus("已载入 " + opened.codecLabel() + "，正在生成缩略图…");
                            if (debugAudioPath != null) {
                                audioUri = Uri.fromFile(new File(debugAudioPath));
                                audioName = new File(debugAudioPath).getName();
                                audioDurationMs = 60000L;
                                audioStartMs = 0L;
                                audioLenMs = Math.min(10000L, Math.max(1000L, opened.durationMs));
                                audioMode = 2;
                                updateAudioUi();
                            }
                            if (debugAutoExport) {
                                ui.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        startGenerate();
                                    }
                                }, 1200);
                            }
                            updateAudioUi();
                            setBusy(false);
                        }
                    });
                    // 缩略图后台分批生成，边生成边刷新（大视频也不卡）
                    buildThumbsProgressively(opened);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            postStatus("已载入 " + opened.codecLabel() + "。拖动时间轴选帧，"
                                    + "拖两侧把手裁剪区间，点「设为封面」锁定当前帧。");
                        }
                    });
                    if (old != null) {
                        final FrameSource o = old;
                        worker.execute(new Runnable() {
                            @Override
                            public void run() {
                                o.close();
                            }
                        });
                    }
                } catch (final Throwable t) {
                    if (fs != null) {
                        fs.close();
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            postStatus("打开失败：" + t.getMessage());
                            toast("打开失败");
                        }
                    });
                }
            }
        });
    }

    /** 分批抽缩略图：每抽 3 张就刷新一次时间轴，避免长时间空白 */
    private void buildThumbsProgressively(FrameSource fs) {
        long dur = fs.durationMs;
        if (dur <= 0) {
            return;
        }
        long t0 = System.currentTimeMillis();
        List<Bitmap> list = new ArrayList<Bitmap>();
        final List<Bitmap> shown = new ArrayList<Bitmap>();
        for (int i = 0; i < THUMB_COUNT; i++) {
            long t = (long) ((double) i / (double) (THUMB_COUNT - 1) * dur * 1000d);
            Bitmap bmp = null;
            try {
                bmp = fs.thumbAt(Math.max(0, t), THUMB_SIDE);
            } catch (Throwable ignored) {
            }
            if (bmp != null) {
                list.add(bmp);
                shown.add(bmp);
            }
            if (shown.size() >= 3 || i == THUMB_COUNT - 1) {
                final List<Bitmap> batch = new ArrayList<Bitmap>(shown);
                shown.clear();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (source != fs) {
                            return;
                        }
                        timeline.setThumbs(batch);
                    }
                });
            }
        }
        android.util.Log.i("LPS", "thumbs=" + (System.currentTimeMillis() - t0)
                + "ms count=" + list.size());
    }

    private void onImagePicked(final Uri uri) {
        if (busy) {
            toast("正在处理，请稍候");
            return;
        }
        setBusy(true);
        postStatus("正在读取封面图片…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final Bitmap bmp = BitmapUtil.decodeImage(MainActivity.this, uri, COVER_MAX);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            clearCropMode();
                            recycleQuietly(coverBmp);
                            recycleQuietly(coverOriginal);
                            coverOriginal = null;
                            coverBmp = bmp;
                            coverFromImage = true;
                            updateAudioUi();
                            updateCoverBadge();
                            manualRotation = 0;
                            cropOverlay.setBitmapSize(bmp.getWidth(), bmp.getHeight());
                            showPreviewCopy(bmp);
                            postStatus("已上传封面图（" + bmp.getWidth() + "×" + bmp.getHeight()
                                    + "）。可继续「框选裁切」，或直接导出。");
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            postStatus("读取图片失败：" + t.getMessage());
                        }
                    });
                }
            }
        });
    }

    /** 打点：把播放头所在帧设为封面 */
    private void captureCover(boolean announce) {
        final FrameSource fs = source;
        if (fs == null) {
            if (announce) {
                toast("请先选择视频");
            }
            return;
        }
        if (busy) {
            return;
        }
        final long timeUs = currentTimeUs();
        final int rotate = manualRotation;
        final int nativeMax = Math.min(COVER_MAX, Math.max(1080, Math.max(fs.width, fs.height)));
        if (announce) {
            setBusy(true);
            postStatus("正在取当前帧…");
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Bitmap bmp = fs.frameAt(timeUs, true, nativeMax);
                    if (bmp != null && rotate != 0) {
                        bmp = BitmapUtil.rotateCopy(bmp, rotate);
                    }
                    final Bitmap cover = bmp;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (announce) {
                                setBusy(false);
                            }
                            if (cover == null) {
                                if (announce) {
                                    postStatus("这一帧无法解码，请换一个时间点。");
                                }
                                return;
                            }
                            clearCropMode();
                            recycleQuietly(coverBmp);
                            coverBmp = cover;
                            recycleQuietly(coverOriginal);
                            coverOriginal = null;
                            coverFromImage = false;
                            coverTimeUs = timeUs;
                            cropOverlay.setBitmapSize(cover.getWidth(), cover.getHeight());
                            timeline.setCover(timeUs / 1000L);
                            updateCoverBadge();
                            showPreviewCopy(cover);
                            if (announce) {
                                postStatus("封面已打点在 " + formatTime(timeUs / 1000L)
                                        + "（" + cover.getWidth() + "×" + cover.getHeight() + "）");
                            }
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (announce) {
                                setBusy(false);
                                postStatus("取帧失败：" + t.getMessage());
                            }
                        }
                    });
                }
            }
        });
    }

    private void rotateCover() {
        if (busy) {
            return;
        }
        manualRotation = (manualRotation + 90) % 360;
        if (coverBmp != null) {
            Bitmap rotated = BitmapUtil.rotateCopy(coverBmp, 90);
            recycleQuietly(coverBmp);
            coverBmp = rotated;
            if (coverOriginal != null) {
                recycleQuietly(coverOriginal);
                coverOriginal = null;
            }
            clearCropMode();
            cropOverlay.setBitmapSize(rotated.getWidth(), rotated.getHeight());
            updateCoverBadge();
            showPreviewCopy(rotated);
            postStatus("封面已旋转（累计 " + manualRotation + "°）");
        } else if (previewBmp != null) {
            Bitmap rotated = BitmapUtil.rotateCopy(previewBmp, 90);
            previewBmp = null;
            updateCoverBadge();
            showPreview(rotated);
            postStatus("预览已旋转（累计 " + manualRotation + "°），打点取帧时同样生效");
        } else {
            toast("还没有预览画面");
        }
    }

    // ------------------------------------------------------------ 裁切

    private void toggleCrop() {
        if (busy) {
            return;
        }
        if (coverBmp == null) {
            toast("请先「打点」选封面，或上传一张封面图");
            return;
        }
        cropModeActive = !cropModeActive;
        if (cropModeActive) {
            cropOverlay.setBitmapSize(coverBmp.getWidth(), coverBmp.getHeight());
            cropOverlay.setCropMode(true);
            btnCrop.setText("取消框选");
            btnCrop.setActive(true);
            btnCrop.setTextColor(0xFFFFFFFF);
            btnCrop.setIcon(R.drawable.ic_crop, 14, 0xFFFFFFFF);
            tvCropBanner.setVisibility(View.VISIBLE);
            btnPreview.setVisibility(View.GONE);
            postStatus("在预览图上按住并拖出一个框，松手即完成裁切。");
        } else {
            clearCropMode();
            postStatus("已取消框选。");
        }
    }

    private void clearCropMode() {
        cropModeActive = false;
        btnCrop.setText(R.string.crop_short);
        btnCrop.setActive(false);
        btnCrop.setTextColor(0xFF0E1525);
        btnCrop.setIcon(R.drawable.ic_crop, 14, 0xFF0E1525);
        tvCropBanner.setVisibility(View.GONE);
        if (source != null) {
            btnPreview.setVisibility(View.VISIBLE);
        }
        cropOverlay.setCropMode(false);
        cropOverlay.clearSelection();
    }

    private void applyCrop(int left, int top, int width, int height) {
        Bitmap src = coverBmp;
        if (src == null) {
            return;
        }
        try {
            Bitmap cropped = Bitmap.createBitmap(src, left, top, width, height);
            if (cropped == null) {
                return;
            }
            if (coverOriginal == null) {
                coverOriginal = src;
            } else if (src != coverOriginal) {
                recycleQuietly(src);
            }
            coverBmp = cropped;
            cropOverlay.setBitmapSize(cropped.getWidth(), cropped.getHeight());
            clearCropMode();
            showPreviewCopy(cropped);
            postStatus("已裁切为 " + cropped.getWidth() + "×" + cropped.getHeight());
        } catch (Throwable t) {
            postStatus("裁切失败：" + t.getMessage());
        }
    }

    private void resetCrop() {
        if (coverOriginal == null) {
            toast("还没有裁切过");
            return;
        }
        if (coverBmp != coverOriginal) {
            recycleQuietly(coverBmp);
        }
        coverBmp = coverOriginal;
        coverOriginal = null;
        clearCropMode();
        cropOverlay.setBitmapSize(coverBmp.getWidth(), coverBmp.getHeight());
        showPreviewCopy(coverBmp);
        postStatus("已还原为裁切前的封面。");
    }

    // ------------------------------------------------------------ 预览 / 时间轴

    private long currentTimeUs() {
        return timeline.getPlayhead() * 1000L;
    }

    private void step(long deltaMs) {
        if (source == null) {
            return;
        }
        long target = timeline.getPlayhead() + deltaMs;
        if (target < 0) {
            target = 0;
        }
        if (source.durationMs > 0 && target > source.durationMs - 1) {
            target = source.durationMs - 1;
        }
        timeline.setPlayhead(target);
        previewTargetUs = target * 1000L;
        refreshTimeLabels();
        requestPreview(true);
    }

    private void requestPreview(final boolean accurate) {
        final FrameSource fs = source;
        if (fs == null) {
            return;
        }
        if (!accurate && previewBusy) {
            return;
        }
        ui.removeCallbacks(previewTask);
        previewBusy = true;
        final long timeUs = previewTargetUs >= 0L ? previewTargetUs : currentTimeUs();
        final int mySeq = ++previewSeq;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = fs.frameAt(timeUs, accurate, PREVIEW_MAX);
                } catch (Throwable ignored) {
                }
                final Bitmap result = bmp;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        previewBusy = false;
                        if (mySeq != previewSeq) {
                            recycleQuietly(result);   // 已有更新的请求，丢弃旧帧
                            return;
                        }
                        if (result != null) {
                            showPreview(result);
                        }
                    }
                });
            }
        });
    }

    private void showPreview(Bitmap bmp) {
        if (isFinishing()) {
            recycleQuietly(bmp);
            return;
        }
        Bitmap old = previewBmp;
        previewBmp = bmp;
        ivPreview.setImageBitmap(bmp);
        emptyStage.setVisibility(View.GONE);
        if (liquidBackdrop != null && bmp != null) {
            liquidBackdrop.adaptToBitmap(bmp);
        }
        if (old != null && old != bmp && old != coverBmp && old != coverOriginal) {
            recycleQuietly(old);
        }
    }

    private void showPreviewCopy(Bitmap bmp) {
        if (bmp == null) {
            return;
        }
        Bitmap copy = BitmapUtil.scaleCopy(bmp, PREVIEW_MAX);
        if (copy == bmp) {
            try {
                copy = bmp.copy(Bitmap.Config.ARGB_8888, false);
            } catch (Throwable t) {
                copy = null;
            }
        }
        if (copy != null) {
            showPreview(copy);
        }
    }

    private void refreshTimeLabels() {
        FrameSource fs = source;
        long cur = timeline.getPlayhead();
        long start = timeline.getTrimStart();
        long end = timeline.getTrimEnd();
        tvTime.setText("当前 " + formatTime(cur) + (fs == null ? "" : " / " + formatTime(fs.durationMs)));
        if (fs == null) {
            tvTrimInfo.setText("");
            return;
        }
        tvTrimInfo.setText(String.format(Locale.US, "导出 %.1f 秒（%s – %s）",
                (end - start) / 1000f, formatTime(start), formatTime(end)));
    }

    private static int clampInt(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x20 && ch <= 0x7E) {
                sb.append(ch);
            }
        }
        String out = sb.toString().trim();
        return out.length() > 40 ? out.substring(0, 40) : out;
    }

    // ------------------------------------------------------------ 生成

    private static String modeLabel(int mode) {
        if (mode == MotionPhotoWriter.MODE_VIVO) {
            return "适配 VIVO";
        }
        if (mode == MotionPhotoWriter.MODE_XIAOMI) {
            return "适配 小米";
        }
        if (mode == MotionPhotoWriter.MODE_SAMSUNG) {
            return "适配 三星";
        }
        return "适配 OPPO";
    }

    private void startGenerate() {
        android.util.Log.i("LPS", "startGenerate busy=" + busy + " src=" + (source != null) + " uri=" + (videoUri != null) + " audioMode=" + audioMode + " audio=" + audioUri);
        if (source == null || videoUri == null) {
            toast("请先选择视频");
            return;
        }
        if (busy) {
            return;
        }
        formatPick = clampInt(prefs.getInt("format_pick", 0), 0, FORMAT_PICKS.length - 1);
        formatMode = (formatPick <= 0) ? detectBrandFormat() : FORMAT_MODES[formatPick];
        if (formatMode < 0) {
            toast("该品牌暂未适配");
            postStatus("检测到 " + safe(Build.MANUFACTURER) + " " + safe(Build.MODEL)
                    + "：该品牌暂未适配，暂时无法导出实况照片。");
            updateBrandLabel();
            return;
        }
        if (!ensureSavePermission()) {
            pendingGenerate = true;
            return;
        }

        final FrameSource fs = source;
        final Uri vUri = videoUri;
        final long trimStartMs = timeline.getTrimStart();
        final long trimEndMs = timeline.getTrimEnd();
        final long trimLenMs = Math.max(0, trimEndMs - trimStartMs);
        final long trimStartUs = trimStartMs * 1000L;
        final long totalUs = trimLenMs * 1000L;

        long clipLimit = clipLimitMs();
        if (clipLimit > 0 && trimLenMs > clipLimit + 120L) {
            toast("导出时长超过「" + CLIP_LABELS[clipMode] + "」上限");
            postStatus(String.format(Locale.US,
                    "当前区间 %.1f 秒，超过预设的 %d 秒。请把时间轴把手往里收（只能更短），"
                            + "或把「时长」改回「完整视频」。",
                    trimLenMs / 1000f, clipLimit / 1000L));
            return;
        }

        final boolean coverLocked = coverBmp != null;
        final long coverUs;
        if (coverFromImage) {
            coverUs = -1L;
        } else if (coverLocked) {
            long off = coverTimeUs - trimStartUs;
            coverUs = (off >= 0 && off < totalUs) ? off : 0L;
        } else {
            long off = currentTimeUs() - trimStartUs;
            coverUs = (off >= 0 && off < totalUs) ? off : 0L;
        }
        final long seekUs = coverLocked ? coverTimeUs : currentTimeUs();
        final boolean keepCoverSize = coverFromImage && coverMode == 1;
        final int maxSide = keepCoverSize ? 0
                : Math.max(1080, Math.min(COVER_MAX, Math.max(fs.width, fs.height)));
        final int q = qualityMode == 1 ? 82 : 96;
        final int chosenFormat = formatMode;
        final boolean coverIsImage = coverFromImage;
        final int rotate = manualRotation;
        final Bitmap lockedCover = coverBmp;
        final String deviceMake = safe(Build.MANUFACTURER);
        final String deviceModel = safe(Build.MODEL);

        setBusy(true);
        pbProgress.setIndeterminate(true);
        pbProgress.setVisibility(View.VISIBLE);
        postStatus("开始导出…");

        worker.execute(new Runnable() {
            @Override
            public void run() {
                File tempVideo = null;
                InputStream videoIn = null;
                GallerySaver.Target target = null;
                try {
                    postStatus("① 准备封面…");
                    Bitmap cover = lockedCover;
                    if (cover == null) {
                        cover = fs.frameAt(seekUs, true,
                                Math.min(COVER_MAX, Math.max(1080, Math.max(fs.width, fs.height))));
                        if (cover != null && rotate != 0) {
                            cover = BitmapUtil.rotateCopy(cover, rotate);
                        }
                    }
                    if (cover == null) {
                        throw new java.io.IOException("无法解出封面帧，请换一个时间点");
                    }
                    Bitmap scaledCover = BitmapUtil.scaleCopy(cover, maxSide);
                    byte[] coverJpeg = BitmapUtil.compressJpeg(scaledCover, q);
                    if (scaledCover != cover) {
                        recycleQuietly(scaledCover);
                    }

                    postStatus("② 转码为 H.264（区间 " + formatTime(trimStartMs)
                            + " – " + formatTime(trimEndMs) + "）…");
                    String payloadNote;
                    File transcoded = null;
                    final String sourceAudioInfo = probeAudioOfUri(vUri);
                    try {
                        long srcBitrate = debugForceBitrate > 0 ? debugForceBitrate : estimateSourceBitrate(fs);
                        long targetBitrate = qualityMode == 1
                                ? (srcBitrate > 0 ? Math.max(2_000_000L, srcBitrate / 2) : 0L)
                                : srcBitrate;
                        int audioPlan = audioMode;
                        File customAudioFile = null;
                        if (audioPlan == 2) {
                            if (audioUri == null) {
                                audioPlan = 0;
                            } else {
                                try {
                                    customAudioFile = AudioEncoder.encodeToAac(MainActivity.this, audioUri,
                                            audioStartMs * 1000L, audioLenMs * 1000L, getCacheDir());
                                } catch (Throwable ae) {
                                    customAudioFile = null;
                                    audioPlan = 0;   // 自定义音频失败 → 回退原声
                                    android.util.Log.i("LPS", "custom audio failed: " + ae);
                                    postStatus("自定义音频准备失败，已回退原声：" + ae.getMessage());
                                }
                            }
                        }
                        transcoded = VideoTranscoder.transcode(MainActivity.this, vUri,
                                trimStartUs, trimLenMs > 0 ? totalUs : -1L,
                                fs.rotationDegrees(), targetBitrate, audioPlan, customAudioFile,
                                debugMaxSide, getCacheDir());
                        payloadNote = "视频：H.264 转码（" + probeAudioOfFile(transcoded)
                                + "，源：" + sourceAudioInfo + "）";
                    } catch (Throwable te) {
                        transcoded = null;
                        payloadNote = "视频：转码失败已回退（" + te.getMessage() + "）";
                    }

                    long videoLength;
                    long tsUs;
                    if (transcoded != null) {
                        tempVideo = transcoded;
                        videoLength = tempVideo.length();
                        tsUs = coverIsImage ? -1L : coverUs;
                    } else if (trimStartUs == 0 && trimLenMs >= fs.durationMs - 1
                            && MotionPhotoWriter.isPlainMp4(MainActivity.this, vUri)) {
                        postStatus("② 读取原始视频数据…");
                        videoLength = MotionPhotoWriter.lengthOf(MainActivity.this, vUri);
                        if (videoLength <= 0) {
                            throw new java.io.IOException("无法确定视频大小");
                        }
                        tsUs = coverIsImage ? -1L : coverUs;
                        payloadNote = "视频：原样拷贝";
                    } else {
                        postStatus("② 无损转封装视频…");
                        tempVideo = MotionPhotoWriter.remuxToMp4(MainActivity.this, vUri,
                                trimStartUs, trimLenMs > 0 ? totalUs : -1L,
                                fs.rotationDegrees(), getCacheDir());
                        videoLength = tempVideo.length();
                        tsUs = coverIsImage ? -1L : coverUs;
                        payloadNote = "视频：无损转封装";
                    }
                    final String videoNote = payloadNote;

                    postStatus("③ 写入实况元数据（" + modeLabel(chosenFormat) + "）…");
                    byte[] jpeg = MotionPhotoWriter.buildLivePhotoJpeg(
                            coverJpeg, videoLength, tsUs, chosenFormat, deviceMake, deviceModel);

                    postStatus("④ 写入相册 DCIM/LivePhoto …");
                    String name = GallerySaver.newFileName(
                            chosenFormat == MotionPhotoWriter.MODE_XIAOMI ? "MVIMG_" : "IMG_", "");
                    target = GallerySaver.open(MainActivity.this, name);
                    videoIn = tempVideo != null
                            ? MotionPhotoWriter.openFileStream(tempVideo)
                            : MotionPhotoWriter.openVideoStream(MainActivity.this, vUri);
                    byte[] trailer = chosenFormat == MotionPhotoWriter.MODE_HONOR
                            ? MotionPhotoWriter.buildHonorTail(videoLength,
                            tsUs > 0 ? tsUs / 1000L : 0L, trimLenMs)
                            : MotionPhotoWriter.extraTrailerFor(chosenFormat);
                    long written = MotionPhotoWriter.writeAll(target.out, jpeg, videoIn, videoLength,
                            trailer);
                    BitmapUtil.closeQuietly(videoIn);
                    videoIn = null;
                    Uri saved = GallerySaver.finish(MainActivity.this, target);
                    target = null;

                    final Uri savedUri = saved;
                    final String path = "DCIM/" + GallerySaver.ALBUM + "/" + name;
                    final long total = written + jpeg.length;
                    final String note = videoNote;
                    final int formatUsed = chosenFormat;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            pbProgress.setVisibility(View.GONE);
                            setBusy(false);
                            lastUri = savedUri;
                            String msg = "文件：" + path
                                    + "\n大小：" + BitmapUtil.humanSize(total)
                                    + "\n格式：" + modeLabel(formatUsed)
                                    + "\n" + note;
                            postStatus(msg);
                            showResultDialog(msg);
                        }
                    });
                } catch (final Throwable t) {
                    BitmapUtil.closeQuietly(videoIn);
                    videoIn = null;
                    if (target != null) {
                        try {
                            BitmapUtil.closeQuietly(target.out);
                        } catch (Throwable ignored) {
                        }
                        try {
                            if (target.uri != null) {
                                getContentResolver().delete(target.uri, null, null);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    final String msg = t.getMessage() == null ? t.toString() : t.getMessage();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            pbProgress.setVisibility(View.GONE);
                            setBusy(false);
                            postStatus("导出失败：" + msg);
                        }
                    });
                } finally {
                    BitmapUtil.closeQuietly(videoIn);
                    if (tempVideo != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tempVideo.delete();
                    }
                }
            }
        });
    }

    private void showResultDialog(String msg) {
        try {
            AlertDialog.Builder b = new AlertDialog.Builder(this)
                    .setTitle("导出完成")
                    .setMessage(msg)
                    .setNegativeButton("知道了", null);
            if (lastUri != null) {
                b.setPositiveButton("分享", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        shareResult();
                    }
                });
                b.setNeutralButton("打开", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        openResult();
                    }
                });
            }
            b.show();
        } catch (Throwable ignored) {
        }
    }

    private boolean ensureSavePermission() {
        if (Build.VERSION.SDK_INT >= 29 || Build.VERSION.SDK_INT < 23) {
            return true;
        }
        boolean granted;
        try {
            granted = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            granted = true;
        }
        if (granted) {
            return true;
        }
        try {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERM);
        } catch (Throwable t) {
            return true;
        }
        return false;
    }

    private void shareResult() {
        if (lastUri == null) {
            toast("还没有导出文件");
            return;
        }
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("image/jpeg");
            share.putExtra(Intent.EXTRA_STREAM, lastUri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "分享实况照片"));
        } catch (Throwable t) {
            toast("分享失败：" + t.getMessage());
        }
    }

    private void openResult() {
        if (lastUri == null) {
            toast("还没有导出文件");
            return;
        }
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(lastUri, "image/jpeg");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(view);
        } catch (Throwable t) {
            toast("没有可以打开它的应用");
        }
    }

    // ------------------------------------------------------------ 工具

    private String buildInfoText(FrameSource fs, String name) {
        StringBuilder sb = new StringBuilder();
        sb.append(fs.codecLabel());
        sb.append(" · ").append(fs.width).append("×").append(fs.height);
        if (fs.rotation != 0) {
            sb.append(" · ").append(fs.rotation).append("°");
        }
        sb.append(" · ").append(String.format(Locale.US, "%.1fs", fs.durationMs / 1000f));
        return sb.toString();
    }

    private String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) {
                    return n;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) {
                try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
        }
        String p = uri.getLastPathSegment();
        return p == null ? "" : p;
    }

    private void setBusy(boolean b) {
        busy = b;
        boolean hasVideo = source != null;
        boolean hasMedia = hasVideo || coverFromImage;
        btnPickVideo.setEnabled(!b);
        btnPickLive.setEnabled(!b);
        btnPickImage.setEnabled(!b);
        btnUseFrame.setEnabled(!b && hasVideo);
        btnGenerate.setEnabled(!b);
        btnRotate.setEnabled(!b && hasMedia);
        btnCrop.setEnabled(!b && coverBmp != null);
        btnCropReset.setEnabled(!b && coverOriginal != null);
        btnPreview.setEnabled(!b && hasVideo);
        segQuality.setEnabled(!b);
        segCover.setEnabled(!b);
        segCover.setItemEnabled(1, coverFromImage);
        segAudio.setEnabled(!b);
        btnPickAudio.setEnabled(!b);
        tvAudioInfo.setEnabled(!b);
        segClip.setEnabled(!b);
        rowFormat.setEnabled(!b);
        btnMinus1s.setEnabled(!b && hasVideo);
        btnMinusFrame.setEnabled(!b && hasVideo);
        btnPlusFrame.setEnabled(!b && hasVideo);
        btnPlus1s.setEnabled(!b && hasVideo);
        timeline.setEnabled(!b);
        if (!b) {
            pbProgress.setVisibility(View.GONE);
            if (pendingVideoUri != null && source == null) {
                final Uri u = pendingVideoUri;
                pendingVideoUri = null;
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        onVideoPicked(u);
                    }
                }, 200);
            }
        }
    }

    private void postStatus(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                tvStatus.setText(msg);
                if (statusCard != null) {
                    statusCard.setVisibility(msg == null || msg.trim().length() == 0
                            ? View.GONE : View.VISIBLE);
                }
            }
        });
        if (Looper.myLooper() == Looper.getMainLooper()) {
            tvStatus.setText(msg);
            if (statusCard != null) {
                statusCard.setVisibility(msg == null || msg.trim().length() == 0
                        ? View.GONE : View.VISIBLE);
            }
        }
    }

    private void toast(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void recycleQuietly(Bitmap b) {
        if (b != null) {
            try {
                b.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ 预览播放

    /** 预览：把将要写入实况的那段视频无损转封装后直接播放 */
    // ------------------------------------------------------------ 检查更新

    private boolean updateChecking;
    private String pendingApkPath;

    private void checkUpdateOnStart() {
        if (updateChecking) {
            return;
        }
        updateChecking = true;
        netWorker.execute(new Runnable() {
            @Override
            public void run() {
                final UpdateChecker.Info info;
                try {
                    info = UpdateChecker.check(MainActivity.this);
                } catch (Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            updateChecking = false;
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        updateChecking = false;
                        if (info != null && info.newer) {
                            showUpdateDialog(info);
                        }
                    }
                });
            }
        });
    }

    private void checkUpdateManually() {
        toast("正在检查更新…");
        netWorker.execute(new Runnable() {
            @Override
            public void run() {
                final UpdateChecker.Info info = UpdateChecker.check(MainActivity.this);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (info == null) {
                            toast("检查更新失败：" + "网络不可用或被拦截");
                        } else if (!info.newer) {
                            toast("已是最新版本 v" + UpdateChecker.installedVersionName(MainActivity.this));
                        } else {
                            showUpdateDialog(info);
                        }
                    }
                });
            }
        });
    }

    private void showUpdateDialog(final UpdateChecker.Info info) {
        String msg = "当前版本：" + UpdateChecker.installedVersionName(this)
                + "　→　最新版本：v" + info.versionName;
        if (info.size != null && info.size.length() > 0) {
            msg += "\n安装包大小：" + info.size;
        }
        String log = info.changelog == null ? "" : info.changelog.trim();
        if (log.length() > 0) {
            if (log.length() > 600) {
                log = log.substring(0, 600) + "…";
            }
            msg += "\n\n更新内容：\n" + log;
        }
        msg += "\n\n是否下载并更新？";
        new AlertDialog.Builder(this)
                .setTitle("发现新版本 v" + info.versionName)
                .setMessage(msg)
                .setPositiveButton("立即更新", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        startUpdateDownload(info);
                    }
                })
                .setNegativeButton("以后再说", null)
                .show();
    }

    private void startUpdateDownload(final UpdateChecker.Info info) {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("正在下载 v" + info.versionName);
        pd.setMessage("准备中…");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        try {
            pd.show();
        } catch (Throwable ignored) {
        }
        netWorker.execute(new Runnable() {
            @Override
            public void run() {
                final File apk = UpdateChecker.download(MainActivity.this, info,
                        new UpdateChecker.Progress() {
                            @Override
                            public void onProgress(final int percent) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        pd.setProgress(percent);
                                        pd.setMessage("已下载 " + percent + "%");
                                    }
                                });
                            }
                        });
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            pd.dismiss();
                        } catch (Throwable ignored) {
                        }
                        if (apk == null) {
                            toast("下载失败，请检查网络或用浏览器打开仓库手动下载");
                            return;
                        }
                        pendingApkPath = apk.getAbsolutePath();
                        // 安全校验：下载到的包必须真的比当前版本新
                        try {
                            android.content.pm.PackageInfo pi = getPackageManager()
                                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
                            if (pi != null && pi.versionCode
                                    <= UpdateChecker.installedVersionCode(MainActivity.this)) {
                                toast("安装包版本未更新（" + pi.versionCode + "），已取消安装");
                                return;
                            }
                        } catch (Throwable ignored) {
                        }
                        installApk(apk);
                    }
                });
            }
        });
    }

    private void installApk(File apk) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                if (!getPackageManager().canRequestPackageInstalls()) {
                    toast("请允许本应用安装未知应用，然后重新点「导出实况」旁的更新提示");
                    Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            Uri uri = ApkProvider.uriFor(this, apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            toast("安装失败：" + t.getMessage());
        }
    }

    private void openLivePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, REQ_PICK_LIVE);
        } catch (Throwable t) {
            toast("打开相册失败：" + t.getMessage());
        }
    }

    private void openSplit(Uri uri) {
        try {
            Intent i = new Intent(this, SplitActivity.class);
            i.putExtra(SplitActivity.EXTRA_URI, uri.toString());
            startActivity(i);
        } catch (Throwable t) {
            toast("打开拆解页失败：" + t.getMessage());
        }
    }

    // ------------------------------------------------------------ 自定义音频

    private void pickAudio() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("audio/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, REQ_AUDIO);
            return;
        } catch (Throwable ignored) {
        }
        try {
            startActivityForResult(new Intent(Intent.ACTION_PICK,
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI), REQ_AUDIO);
        } catch (Throwable t) {
            toast("没有找到可用的音频选择器");
        }
    }

    private void onAudioPicked(final Uri uri) {
        toast("正在读取音频…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                String name = queryDisplayName(uri);
                long dur = 0L;
                android.media.MediaExtractor ex = null;
                android.os.ParcelFileDescriptor pfd = null;
                try {
                    pfd = IoUtil.openReadFd(MainActivity.this, uri);
                    if (pfd != null) {
                        ex = new android.media.MediaExtractor();
                        ex.setDataSource(pfd.getFileDescriptor());
                        for (int i = 0; i < ex.getTrackCount(); i++) {
                            android.media.MediaFormat f = ex.getTrackFormat(i);
                            String m = f.containsKey(android.media.MediaFormat.KEY_MIME)
                                    ? f.getString(android.media.MediaFormat.KEY_MIME) : null;
                            if (m != null && m.startsWith("audio/")) {
                                if (f.containsKey(android.media.MediaFormat.KEY_DURATION)) {
                                    dur = f.getLong(android.media.MediaFormat.KEY_DURATION) / 1000L;
                                }
                                break;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (ex != null) {
                        try { ex.release(); } catch (Throwable ignored) { }
                    }
                    if (pfd != null) {
                        try { pfd.close(); } catch (Throwable ignored) { }
                    }
                }
                final String fname = name;
                final long total = dur;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        audioUri = uri;
                        audioName = fname;
                        audioDurationMs = total > 0 ? total : 60000L;
                        long videoLen = timeline == null ? 0L
                                : Math.max(500L, timeline.getTrimEnd() - timeline.getTrimStart());
                        audioLenMs = Math.min(audioDurationMs,
                                videoLen > 0 ? videoLen : Math.min(audioDurationMs, 10000L));
                        audioStartMs = 0L;
                        updateAudioUi();
                        showAudioTrimDialog();
                    }
                });
            }
        });
    }

    /** 自定义音频的起止裁剪 Liquid Glass 对话框 */
    private void showAudioTrimDialog() {
        if (audioUri == null) {
            return;
        }
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setDimAmount(0.48f);
        }

        final float d = getResources().getDisplayMetrics().density;
        final int pad = Math.round(18 * d);
        final long total = Math.max(1000L, audioDurationMs);
        final long prevStart = audioStartMs;
        final long prevLen = audioLenMs;

        LiquidGlassLayout card = new LiquidGlassLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLiquidStyle(LiquidGlassHelper.Style.DIALOG_CARD, 26f);
        card.setPadding(pad, pad, pad, Math.round(16 * d));
        if (Build.VERSION.SDK_INT >= 21) {
            card.setElevation(18 * d);
        }

        TextView title = new TextView(this);
        title.setText("裁剪自定义音频");
        title.setTextColor(0xFF0E1525);
        title.setTextSize(17f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(title);

        if (audioName != null && audioName.length() > 0) {
            TextView sub = new TextView(this);
            sub.setText(audioName + "（总长 " + formatTime(total) + "）");
            sub.setTextColor(0xFF5D6B82);
            sub.setTextSize(11.5f);
            sub.setPadding(0, Math.round(4 * d), 0, Math.round(12 * d));
            card.addView(sub);
        }

        final TextView startLabel = new TextView(this);
        startLabel.setTextColor(0xFF0E1525);
        startLabel.setTextSize(13f);
        startLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (Build.VERSION.SDK_INT >= 21) {
            startLabel.setFontFeatureSettings("tnum");
        }
        final SeekBar startBar = new SeekBar(this);

        final TextView lenLabel = new TextView(this);
        lenLabel.setTextColor(0xFF0E1525);
        lenLabel.setTextSize(13f);
        lenLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        lenLabel.setPadding(0, Math.round(10 * d), 0, 0);
        if (Build.VERSION.SDK_INT >= 21) {
            lenLabel.setFontFeatureSettings("tnum");
        }
        final SeekBar lenBar = new SeekBar(this);

        startBar.setMax((int) (total / 100L));
        lenBar.setMax((int) (total / 100L));
        startBar.setProgress((int) Math.min(startBar.getMax(), audioStartMs / 100L));
        lenBar.setProgress((int) Math.min(lenBar.getMax(), audioLenMs / 100L));

        startLabel.setText("起始：" + formatTime(audioStartMs));
        lenLabel.setText("使用长度：" + formatTime(audioLenMs));
        card.addView(startLabel);
        card.addView(startBar);
        card.addView(lenLabel);
        card.addView(lenBar);

        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                long s = startBar.getProgress() * 100L;
                long len = Math.max(500L, lenBar.getProgress() * 100L);
                if (s + len > total) {
                    len = Math.max(500L, total - s);
                }
                audioStartMs = s;
                audioLenMs = len;
                startLabel.setText("起始：" + formatTime(s));
                lenLabel.setText("使用长度：" + formatTime(len));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        };
        startBar.setOnSeekBarChangeListener(l);
        lenBar.setOnSeekBarChangeListener(l);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = Math.round(16 * d);

        LiquidGlassButton btnCancel = new LiquidGlassButton(this);
        btnCancel.setText("取消");
        btnCancel.setTextSize(14f);
        btnCancel.setTextColor(0xFF0E1525);
        btnCancel.setLiquidStyle(LiquidGlassHelper.Style.PILL_SOFT);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                audioStartMs = prevStart;
                audioLenMs = prevLen;
                dialog.dismiss();
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, Math.round(42 * d), 1f);
        cLp.rightMargin = Math.round(10 * d);
        btnRow.addView(btnCancel, cLp);

        LiquidGlassButton btnOk = new LiquidGlassButton(this);
        btnOk.setText("确定");
        btnOk.setTextSize(14f);
        btnOk.setTextColor(0xFFFFFFFF);
        btnOk.setLiquidStyle(LiquidGlassHelper.Style.PILL_PRIMARY);
        btnOk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                updateAudioUi();
                dialog.dismiss();
            }
        });
        btnRow.addView(btnOk, new LinearLayout.LayoutParams(0, Math.round(42 * d), 1f));
        card.addView(btnRow, btnRowLp);

        dialog.setContentView(card);
        if (win != null) {
            int dialogW = Math.round(getResources().getDisplayMetrics().widthPixels * 0.88f);
            win.setLayout(dialogW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private void playPreview() {
        if (previewPlaying) {
            stopVideoPreview("已停止预览。");
            return;
        }
        final FrameSource fs = source;
        if (fs == null || videoUri == null) {
            toast("请先选择视频");
            return;
        }
        if (busy) {
            return;
        }
        final long startMs = timeline.getTrimStart();
        final long endMs = timeline.getTrimEnd();
        final long lenMs = Math.max(500L, endMs - startMs);
        setBusy(true);
        postStatus("正在准备预览（" + String.format(Locale.US, "%.1f", lenMs / 1000f) + " 秒）…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                File tmpOut = null;
                try {
                    long srcBitrate = debugForceBitrate > 0 ? debugForceBitrate : estimateSourceBitrate(fs);
                    long targetBitrate = qualityMode == 1
                            ? (srcBitrate > 0 ? Math.max(2_000_000L, srcBitrate / 2) : 0L)
                            : srcBitrate;
                    int audioPlan = audioMode;
                    File customAudio = null;
                    if (audioPlan == 2) {
                        if (audioUri == null) {
                            audioPlan = 0;
                        } else {
                            try {
                                customAudio = AudioEncoder.encodeToAac(MainActivity.this, audioUri,
                                        audioStartMs * 1000L, audioLenMs * 1000L, getCacheDir());
                            } catch (Throwable ae) {
                                    android.util.Log.i("LPS", "custom audio failed: " + ae);
                                audioPlan = 1;
                            }
                        }
                    }
                    android.util.Log.i("LPS", "preview transcode bitrate=" + targetBitrate + " audioPlan=" + audioPlan + " len=" + lenMs);
                    // 预览走与导出完全相同的转码参数，保证"所见即所得"
                    try {
                        tmpOut = VideoTranscoder.transcode(MainActivity.this, videoUri,
                                startMs * 1000L, lenMs * 1000L, fs.rotationDegrees(),
                                targetBitrate, audioPlan, customAudio, debugMaxSide, getCacheDir());
                    } catch (Throwable te) {
                        android.util.Log.i("LPS", "preview transcode failed: " + te.getMessage());
                        tmpOut = null;
                    }
                    if (tmpOut == null) {
                        // 编码器不支持（如 10bit HEVC 源）：预览回退为无损转封装
                        tmpOut = MotionPhotoWriter.remuxToMp4(MainActivity.this, videoUri,
                                startMs * 1000L, lenMs * 1000L, fs.rotationDegrees(),
                                getCacheDir());
                    }
                    android.util.Log.i("LPS", "preview transcode ok size=" + (tmpOut == null ? -1 : tmpOut.length()));
                    final File f = tmpOut;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            startVideoPreview(f);
                        }
                    });
                } catch (final Throwable t) {
                    if (tmpOut != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tmpOut.delete();
                    }
                    final String msg = t.getMessage() == null ? t.toString() : t.getMessage();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            postStatus("预览失败：" + msg + "\n（只能预览封面静态图）");
                        }
                    });
                }
            }
        });
    }

    private void stopVideoPreview(String statusMsg) {
        previewPlaying = false;
        try {
            if (vvPreview != null) {
                vvPreview.stopPlayback();
                vvPreview.setVisibility(View.GONE);
            }
        } catch (Throwable ignored) {
        }
        ivPreview.setVisibility(View.VISIBLE);
        btnPreview.setText(R.string.preview_play);
        btnPreview.setIcon(R.drawable.ic_play, 13, 0xFFFFFFFF);
        if (currentPreviewFile != null) {
            //noinspection ResultOfMethodCallIgnored
            currentPreviewFile.delete();
            currentPreviewFile = null;
        }
        if (statusMsg != null) {
            postStatus(statusMsg);
        }
    }

    private void startVideoPreview(final File f) {
        try {
            currentPreviewFile = f;
            previewPlaying = true;
            ivPreview.setVisibility(View.INVISIBLE);
            emptyStage.setVisibility(View.GONE);
            vvPreview.setVisibility(View.VISIBLE);
            btnPreview.setText(R.string.preview_stop);
            btnPreview.setIcon(R.drawable.ic_stop, 12, 0xFFFFFFFF);
            vvPreview.setOnCompletionListener(new android.media.MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(android.media.MediaPlayer mp) {
                    stopVideoPreview("预览结束（这就是导出后相册里播放的片段）");
                }
            });
            vvPreview.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(android.media.MediaPlayer mp, int what, int extra) {
                    stopVideoPreview("这段视频无法就地播放（编码不受支持），但导出后的实况仍可在相册播放。");
                    return true;
                }
            });
            vvPreview.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(android.media.MediaPlayer mp) {
                    mp.setLooping(false);
                    vvPreview.start();
                }
            });
            vvPreview.setVideoURI(Uri.fromFile(f));
            postStatus("预览中：正在播放将写入实况的视频片段…");
        } catch (Throwable t) {
            stopVideoPreview("播放失败：" + t.getMessage());
        }
    }

    // ------------------------------------------------------------ 音轨探测（诊断用）

    /** 返回文件里音轨信息，例如 "有 audio/mp4a-latm" / "无音轨" */
    private static String probeAudioOfFile(File f) {
        android.media.MediaExtractor ex = null;
        try {
            ex = new android.media.MediaExtractor();
            ex.setDataSource(f.getAbsolutePath());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                android.media.MediaFormat fmt = ex.getTrackFormat(i);
                String m = fmt.containsKey(android.media.MediaFormat.KEY_MIME)
                        ? fmt.getString(android.media.MediaFormat.KEY_MIME) : "";
                if (m != null && m.startsWith("audio/")) {
                    return "有音轨 " + m;
                }
            }
            return "无音轨";
        } catch (Throwable t) {
            return "音轨未知";
        } finally {
            if (ex != null) {
                try {
                    ex.release();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private String probeAudioOfUri(Uri uri) {
        android.media.MediaExtractor ex = null;
        android.os.ParcelFileDescriptor pfd = null;
        try {
            pfd = IoUtil.openReadFd(this, uri);
            if (pfd == null) {
                return "?";
            }
            ex = new android.media.MediaExtractor();
            ex.setDataSource(pfd.getFileDescriptor());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                android.media.MediaFormat fmt = ex.getTrackFormat(i);
                String m = fmt.containsKey(android.media.MediaFormat.KEY_MIME)
                        ? fmt.getString(android.media.MediaFormat.KEY_MIME) : "";
                if (m != null && m.startsWith("audio/")) {
                    return "有 " + m;
                }
            }
            return "源无音频";
        } catch (Throwable t) {
            return "?";
        } finally {
            if (ex != null) {
                try {
                    ex.release();
                } catch (Throwable ignored) {
                }
            }
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String formatTime(long ms) {
        if (ms < 0) {
            return "--:--";
        }
        long totalSec = ms / 1000L;
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        long centi = (ms % 1000L) / 10L;
        return String.format(Locale.US, "%02d:%02d.%02d", min, sec, centi);
    }
}