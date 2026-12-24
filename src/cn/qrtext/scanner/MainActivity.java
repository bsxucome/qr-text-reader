package cn.qrtext.scanner;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class MainActivity extends Activity {
    private static final int CAMERA_PERMISSION = 12;
    private static final int PICK_IMAGE = 14;
    private static final int SAVE_EMBEDDED_IMAGE = 15;
    private static final int PAPER = 0xFFF3F5FC;
    private static final int INK = 0xFF18203A;
    private static final int MUTED = 0xFF505B76;
    private static final int ACCENT = 0xFF3D50BD;
    private static final int DARK = 0xFF12192D;
    private static final int PALE = 0xFFE8ECFF;
    private static final int LINE = 0xFFDFE4F5;
    private static final int MINT = 0xFFA6F3D5;
    private static final float MAX_SOFTWARE_ZOOM = 4f;
    private static final long CAMERA_ZOOM_INTERVAL_MS = 50;
    private static final String AIM = "对准二维码 · 双指缩放";
    private static final String IMPORT_IMAGE = "导入图片";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final QrDecoder decoder = new QrDecoder();
    private TextureView preview;
    private TextView scanStatus;
    private TextView zoomBadge;
    private ImageButton torch;
    private TextView cameraAction;
    private Camera camera;
    private boolean resumed;
    private boolean readingImage;
    private boolean permissionRequested;
    private boolean scannerHasPermission;
    private QrDecoder.Scan result;
    private int encodingIndex;
    private int cameraRotation;
    private int previewWidth;
    private int previewHeight;
    private List<Integer> cameraZoomRatios;
    private int cameraZoomIndex;
    private float zoomRatio = 1f;
    private float requestedZoom = 1f;
    private long lastCameraZoomChange;
    private String previousCameraText;
    private int emptyFrames;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 26) {
            getWindow().setNavigationBarColor(PAPER);
        }
        if (state != null) {
            if (state.containsKey("texts")) {
                result = new QrDecoder.Scan(state.getStringArrayList("encodings"),
                        state.getStringArrayList("texts"));
                encodingIndex = state.getInt("encodingIndex");
            }
            permissionRequested = state.getBoolean("permissionRequested");
        }
        if (result == null) {
            showScanner();
        } else {
            showResult(result, encodingIndex);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (result != null) {
            state.putStringArrayList("encodings", result.encodings);
            state.putStringArrayList("texts", result.texts);
            state.putInt("encodingIndex", encodingIndex);
        }
        state.putBoolean("permissionRequested", permissionRequested);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (result == null && !readingImage && scannerHasPermission != hasCameraPermission()) {
            showScanner();
        } else {
            startCamera();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (result == null) {
            super.onBackPressed();
        } else {
            showScanner();
        }
    }

    private void showScanner() {
        closeCamera();
        result = null;
        scannerHasPermission = hasCameraPermission();
        LinearLayout page = newPage();
        header(page, "扫码读文本", imageImportAction());

        LinearLayout cameraCard = column();
        cameraCard.setBackground(shape(DARK, 26, Color.TRANSPARENT));
        cameraCard.setClipToOutline(true);
        LinearLayout.LayoutParams cameraArea = new LinearLayout.LayoutParams(-1, 0, 1);
        cameraArea.topMargin = dp(12);
        page.addView(cameraCard, cameraArea);
        FrameLayout cameraPanel = new FrameLayout(this);
        cameraCard.addView(cameraPanel, new LinearLayout.LayoutParams(-1, 0, 1));

        preview = new TextureView(this);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bindPreviewGestures();
        cameraPanel.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                startCamera();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                fitPreview();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                if (preview == null || preview.getSurfaceTexture() == surface) {
                    closeCamera();
                }
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) { }
        });
        View guide = new ScanGuide();
        guide.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cameraPanel.addView(guide, new FrameLayout.LayoutParams(-1, -1));

        zoomBadge = text("", 14, Color.WHITE, true);
        zoomBadge.setGravity(Gravity.CENTER);
        zoomBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        zoomBadge.setBackground(shape(0xE51B2540, 14, Color.TRANSPARENT));
        zoomBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams zoomBox = new FrameLayout.LayoutParams(-2, -2,
                Gravity.TOP | Gravity.START);
        zoomBox.topMargin = dp(12);
        zoomBox.setMarginStart(dp(12));
        cameraPanel.addView(zoomBadge, zoomBox);

        torch = new ImageButton(this);
        torch.setPadding(dp(12), dp(12), dp(12), dp(12));
        torch.setImageResource(R.drawable.ic_flash);
        torch.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        torch.setOnClickListener(view -> toggleTorch());
        FrameLayout.LayoutParams torchBox = new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.TOP | Gravity.END);
        torchBox.topMargin = dp(12);
        torchBox.setMarginEnd(dp(12));
        cameraPanel.addView(torch, torchBox);
        updateTorch(false, false);

        scanStatus = text(scannerHasPermission ? "正在打开相机…" : "授权相机后即可扫码",
                14, 0xFFF0F2FF, false);
        scanStatus.setGravity(Gravity.CENTER);
        scanStatus.setPadding(dp(12), dp(10), dp(12), dp(10));
        scanStatus.setMinHeight(dp(46));
        scanStatus.setBackgroundColor(0xFF1B2540);
        scanStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(cameraCard, scanStatus, 0);

        cameraAction = button(scannerHasPermission ? "重试相机" : "开启相机",
                !scannerHasPermission, R.drawable.ic_target, () -> {
                    if (hasCameraPermission()) {
                        startCamera();
                    } else {
                        requestCamera();
                    }
                });
        cameraAction.setVisibility(scannerHasPermission ? View.GONE : View.VISIBLE);
        add(page, cameraAction, 16);
        setContentView(page);
        startCamera();
    }

    private void showResult(QrDecoder.Scan scan, int choice) {
        closeCamera();
        preview = null;
        result = scan;
        encodingIndex = choice;
        readingImage = false;
        String raw = scan.texts.get(choice);
        QrContent content = new QrContent(raw);
        LinearLayout page = newPage();
        header(page, "扫码结果", null);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout.LayoutParams scrollBox = new LinearLayout.LayoutParams(-1, 0, 1);
        scrollBox.topMargin = dp(12);
        page.addView(scroll, scrollBox);
        LinearLayout cards = column();
        cards.setPadding(0, 0, 0, dp(4));
        scroll.addView(cards, new ScrollView.LayoutParams(-1, -2));

        QrImage embeddedImage = QrImage.fromPayload(raw);
        Bitmap embeddedPreview = embeddedImage == null ? null : embeddedImage.preview();
        if (embeddedPreview != null) {
            showEmbeddedImage(page, cards, embeddedImage, embeddedPreview);
            return;
        }

        if (!content.fields.isEmpty()) {
            LinearLayout decoded = card();
            add(cards, decoded, 0);
            add(decoded, text("提取的文本", 14, ACCENT, true), 0);
            boolean several = content.fields.size() > 1;
            for (QrContent.Field field : content.fields) {
                add(decoded, text(field.label, 13, MUTED, true), 14);
                add(decoded, selectable(field.value), 4);
                if (several) {
                    TextView copy = button("复制此项", false, R.drawable.ic_copy,
                            () -> copy(field.value));
                    copy.setContentDescription("复制 " + field.label);
                    LinearLayout.LayoutParams small = new LinearLayout.LayoutParams(-2, -2);
                    small.topMargin = dp(8);
                    decoded.addView(copy, small);
                }
            }
        }

        LinearLayout original = card();
        add(cards, original, content.fields.isEmpty() ? 0 : 12);
        if (content.fields.isEmpty()) {
            add(original, text("原始内容", 14, ACCENT, true), 0);
            add(original, selectable(raw), 10);
        } else {
            LinearLayout details = column();
            TextView disclosure = styledButton("查看原始内容", false, 0);
            add(original, disclosure, 0);
            add(original, details, 10);
            add(details, selectable(raw), 0);
            if (content.fields.size() == 1) {
                add(details, button("复制原始内容", false, R.drawable.ic_copy, () -> copy(raw)), 12);
            }
            details.setVisibility(View.GONE);
            disclosure.setOnClickListener(view -> {
                boolean expanded = details.getVisibility() == View.VISIBLE;
                details.setVisibility(expanded ? View.GONE : View.VISIBLE);
                disclosure.setText(expanded ? "查看原始内容" : "收起原始内容");
            });
        }
        if (scan.texts.size() > 1) {
            add(original, button("切换文字编码", false, () -> new AlertDialog.Builder(this)
                    .setTitle("选择文字编码")
                    .setSingleChoiceItems(scan.encodings.toArray(new String[0]), choice,
                            (dialog, selected) -> {
                                dialog.dismiss();
                                showResult(scan, selected);
                            })
                    .setNegativeButton("取消", null)
                    .show()), 12);
        }

        LinearLayout actions = column();
        add(page, actions, 14);
        if (content.fields.size() == 1) {
            String value = content.fields.get(0).value;
            add(actions, button("复制文本", true, R.drawable.ic_copy, () -> copy(value)), 0);
        } else {
            add(actions, button(content.fields.isEmpty() ? "复制文本" : "复制原始内容",
                    true, R.drawable.ic_copy, () -> copy(raw)), 0);
        }
        add(actions, button("继续扫码", false, R.drawable.ic_target, this::showScanner), 10);
        setContentView(page);
    }

    private void showEmbeddedImage(LinearLayout page, LinearLayout cards, QrImage image, Bitmap bitmap) {
        LinearLayout previewCard = card();
        add(cards, previewCard, 0);
        add(previewCard, text("二维码内嵌图片", 14, ACCENT, true), 0);
        ImageView picture = new ImageView(this);
        picture.setContentDescription("内嵌图片预览");
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setImageBitmap(bitmap);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(216));
        size.topMargin = dp(10);
        previewCard.addView(picture, size);

        LinearLayout actions = column();
        add(page, actions, 14);
        add(actions, button("保存图片", true, () -> chooseImageDestination(image)), 0);
        add(actions, button("继续扫码", false, R.drawable.ic_target, this::showScanner), 10);
        setContentView(page);
    }

    private void chooseImageDestination(QrImage image) {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType(image.mime);
        create.putExtra(Intent.EXTRA_TITLE, "二维码图片." + image.extension);
        try {
            startActivityForResult(create, SAVE_EMBEDDED_IMAGE);
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, "设备上没有可用的文件保存工具", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveEmbeddedImage(Uri uri) {
        if (result == null) return;
        QrImage image = QrImage.fromPayload(result.texts.get(encodingIndex));
        if (image == null) return;
        worker.execute(() -> {
            try (OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("No output stream");
                output.write(image.bytes);
            } catch (IOException | SecurityException error) {
                showSaveStatus("无法保存图片，请重新选择位置");
                return;
            }
            showSaveStatus("图片已保存");
        });
    }

    private void showSaveStatus(String message) {
        runOnUiThread(() -> {
            if (!isDestroyed() && !isFinishing()) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void copy(String value) {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText("二维码内容", value));
        Toast.makeText(this, "复制成功", Toast.LENGTH_SHORT).show();
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestCamera() {
        if (permissionRequested && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            Intent settings = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
            startActivity(settings);
        } else {
            permissionRequested = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == CAMERA_PERMISSION && result == null) {
            if (hasCameraPermission() && !scannerHasPermission) {
                showScanner();
            } else if (!hasCameraPermission()) {
                scanStatus.setText("开启相机权限，或导入图片");
            }
        }
    }

    private void pickImage() {
        if (readingImage) {
            return;
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("image/*");
        try {
            startActivityForResult(picker, PICK_IMAGE);
        } catch (android.content.ActivityNotFoundException unavailable) {
            scanStatus.setText("设备上没有可用的图片选择器");
        }
    }

    @Override
    protected void onActivityResult(int request, int status, Intent data) {
        super.onActivityResult(request, status, data);
        if (status != RESULT_OK || data == null || data.getData() == null) return;
        if (request == SAVE_EMBEDDED_IMAGE) {
            saveEmbeddedImage(data.getData());
            return;
        }
        if (request != PICK_IMAGE) return;
        Uri uri = data.getData();
        readingImage = true;
        closeCamera();
        scanStatus.setText("正在识别图片…");
        worker.execute(() -> {
            QrDecoder.Scan decoded = null;
            String failure = "图片中未找到清晰的二维码";
            try {
                int sample;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    sample = QrDecoder.sampleSize(input);
                }
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    decoded = decoder.image(input, sample);
                }
            } catch (IOException | RuntimeException unreadable) {
                failure = "无法读取图片，请重新选择";
            }
            QrDecoder.Scan value = decoded;
            String message = failure;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) {
                    return;
                }
                readingImage = false;
                if (value != null) {
                    showResult(value, 0);
                } else {
                    startCamera();
                    scanStatus.setText(message);
                }
            });
        });
    }

    private void startCamera() {
        if (!resumed || result != null || readingImage || camera != null
                || preview == null || !preview.isAvailable() || !hasCameraPermission()) {
            return;
        }
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int selected = -1;
            for (int index = 0; index < Camera.getNumberOfCameras(); index++) {
                Camera.getCameraInfo(index, info);
                selected = index;
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                    break;
                }
            }
            if (selected < 0) {
                scanStatus.setText("没有可用的相机，可以导入图片");
                return;
            }

            camera = Camera.open(selected);
            Camera.Parameters parameters = camera.getParameters();
            resetZoom(parameters);
            Camera.Size size = choosePreviewSize(parameters.getSupportedPreviewSizes());
            parameters.setPreviewSize(size.width, size.height);
            parameters.setPreviewFormat(ImageFormat.NV21);
            List<String> focusModes = parameters.getSupportedFocusModes();
            if (focusModes != null && focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            } else if (focusModes != null && focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            }
            List<String> flashModes = parameters.getSupportedFlashModes();
            boolean torchAvailable = flashModes != null && flashModes.contains(Camera.Parameters.FLASH_MODE_TORCH);
            camera.setParameters(parameters);
            previewWidth = size.width;
            previewHeight = size.height;
            int display = getWindowManager().getDefaultDisplay().getRotation();
            int displayDegrees = display == Surface.ROTATION_90 ? 90
                    : display == Surface.ROTATION_180 ? 180
                    : display == Surface.ROTATION_270 ? 270 : 0;
            cameraRotation = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                    ? (360 - (info.orientation + displayDegrees) % 360) % 360
                    : (info.orientation - displayDegrees + 360) % 360;
            camera.setDisplayOrientation(cameraRotation);
            preview.getSurfaceTexture().setDefaultBufferSize(previewWidth, previewHeight);
            camera.setPreviewTexture(preview.getSurfaceTexture());
            camera.setErrorCallback((error, failed) -> {
                if (failed == camera) {
                    closeCamera();
                    cameraError("相机已断开，可重试或导入图片");
                }
            });
            fitPreview();
            camera.startPreview();
            autofocus();
            cameraAction.setVisibility(View.GONE);
            scanStatus.setText(AIM);
            updateTorch(torchAvailable, false);
            camera.setOneShotPreviewCallback(this::readFrame);
        } catch (IOException | RuntimeException unavailable) {
            closeCamera();
            cameraError("无法打开相机，可重试或导入图片");
        }
    }

    private void cameraError(String message) {
        scanStatus.setText(message);
        cameraAction.setVisibility(View.VISIBLE);
    }

    private void toggleTorch() {
        if (camera == null) {
            return;
        }
        try {
            Camera.Parameters settings = camera.getParameters();
            boolean enable = !Camera.Parameters.FLASH_MODE_TORCH.equals(settings.getFlashMode());
            settings.setFlashMode(enable ? Camera.Parameters.FLASH_MODE_TORCH : Camera.Parameters.FLASH_MODE_OFF);
            camera.setParameters(settings);
            updateTorch(true, enable);
        } catch (RuntimeException unavailable) {
            updateTorch(false, false);
            Toast.makeText(this, "无法使用补光灯", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateTorch(boolean available, boolean enabled) {
        if (torch == null) {
            return;
        }
        torch.setVisibility(available ? View.VISIBLE : View.GONE);
        torch.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                shape(enabled ? MINT : 0xE51B2540, 15, Color.TRANSPARENT), null));
        torch.setImageTintList(ColorStateList.valueOf(enabled ? DARK : Color.WHITE));
        String action = enabled ? "关闭补光灯" : "开启补光灯";
        torch.setContentDescription(action);
        if (Build.VERSION.SDK_INT >= 26) {
            torch.setTooltipText(action);
        }
    }

    private Camera.Size choosePreviewSize(List<Camera.Size> sizes) {
        Camera.Size best = sizes.get(0);
        double bestScore = Double.MAX_VALUE;
        for (Camera.Size size : sizes) {
            double pixels = (double) size.width * size.height;
            double score = Math.abs(Math.log(pixels / 750_000));
            if (score < bestScore) {
                best = size;
                bestScore = score;
            }
        }
        return best;
    }

    private void autofocus() {
        try {
            if (camera != null
                    && Camera.Parameters.FOCUS_MODE_AUTO.equals(camera.getParameters().getFocusMode())) {
                camera.autoFocus(null);
            }
        } catch (RuntimeException ignored) { }
    }

    private void bindPreviewGestures() {
        GestureDetector taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent event) {
                autofocus();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent event) {
                toggleZoom();
                return true;
            }
        });
        preview.setOnTouchListener(new View.OnTouchListener() {
            private boolean multiplePointers;
            private float previousSpan;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                int action = event.getActionMasked();
                int pointers = event.getPointerCount();
                if (action == MotionEvent.ACTION_DOWN) {
                    multiplePointers = false;
                    previousSpan = 0f;
                }
                if (pointers > 1 && !multiplePointers) {
                    multiplePointers = true;
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    taps.onTouchEvent(cancel);
                    cancel.recycle();
                }
                if (!multiplePointers) {
                    taps.onTouchEvent(event);
                } else if (camera != null && pointers == 2 && action == MotionEvent.ACTION_MOVE) {
                    float span = pinchSpan(event);
                    if (previousSpan > 0f) {
                        requestedZoom = clampZoom(requestedZoom * span / previousSpan);
                        applyZoom(false);
                    } else {
                        requestedZoom = zoomRatio;
                    }
                    previousSpan = span;
                } else if (camera != null && pointers == 2 && action == MotionEvent.ACTION_POINTER_DOWN) {
                    requestedZoom = zoomRatio;
                    previousSpan = pinchSpan(event);
                } else if (previousSpan > 0f) {
                    previousSpan = 0f;
                    if (camera != null && action != MotionEvent.ACTION_CANCEL) {
                        finishZoom();
                    }
                }
                return true;
            }

            private float pinchSpan(MotionEvent event) {
                return Math.max(dp(24), (float) Math.hypot(event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)));
            }
        });
    }

    private void resetZoom(Camera.Parameters parameters) {
        cameraZoomRatios = null;
        cameraZoomIndex = 0;
        zoomRatio = 1f;
        requestedZoom = 1f;
        lastCameraZoomChange = 0;
        zoomBadge.setVisibility(View.GONE);
        if (parameters.isZoomSupported()) {
            parameters.setZoom(0);
            List<Integer> ratios = parameters.getZoomRatios();
            if (ratios != null) {
                int count = Math.min(ratios.size(), parameters.getMaxZoom() + 1);
                if (count > 1 && ratios.get(count - 1) > 100) {
                    cameraZoomRatios = ratios.subList(0, count);
                }
            }
        }
    }

    private float clampZoom(float target) {
        float max = cameraZoomRatios == null ? MAX_SOFTWARE_ZOOM
                : cameraZoomRatios.get(cameraZoomRatios.size() - 1) / 100f;
        return Math.max(1f, Math.min(target, max));
    }

    private int findZoomIndex() {
        int closest = 0;
        int target = Math.round(requestedZoom * 100);
        int distance = Math.abs(cameraZoomRatios.get(0) - target);
        for (int index = 1; index < cameraZoomRatios.size(); index++) {
            int nextDistance = Math.abs(cameraZoomRatios.get(index) - target);
            if (nextDistance < distance) {
                closest = index;
                distance = nextDistance;
            }
        }
        return closest;
    }

    private boolean applyZoom(boolean immediate) {
        if (camera == null) {
            return false;
        }
        if (cameraZoomRatios == null) {
            zoomRatio = requestedZoom;
            fitPreview();
        } else {
            int next = findZoomIndex();
            long now = SystemClock.uptimeMillis();
            if (next == cameraZoomIndex || (!immediate && now - lastCameraZoomChange < CAMERA_ZOOM_INTERVAL_MS)) {
                return true;
            }
            lastCameraZoomChange = now;
            try {
                Camera.Parameters parameters = camera.getParameters();
                parameters.setZoom(next);
                camera.setParameters(parameters);
            } catch (RuntimeException unavailable) {
                return false;
            }
            cameraZoomIndex = next;
            zoomRatio = cameraZoomRatios.get(next) / 100f;
        }
        zoomBadge.setText(zoomText());
        zoomBadge.setVisibility(zoomRatio > 1f ? View.VISIBLE : View.GONE);
        return true;
    }

    private boolean finishZoom() {
        if (!applyZoom(true)) {
            Toast.makeText(this, "变焦失败，请重试", Toast.LENGTH_SHORT).show();
            return false;
        }
        autofocus();
        return true;
    }

    private void toggleZoom() {
        if (camera == null) {
            return;
        }
        requestedZoom = clampZoom(zoomRatio > 1f ? 1f : 2f);
        if (finishZoom()) {
            Toast.makeText(this, zoomRatio > 1f ? "已放大至 " + zoomText() : "已恢复至 1×",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private String zoomText() {
        return BigDecimal.valueOf(Math.round(zoomRatio * 100), 2).stripTrailingZeros().toPlainString() + "×";
    }

    private float previewZoom() {
        return cameraZoomRatios == null ? zoomRatio : 1f;
    }

    private void fitPreview() {
        if (preview == null || previewWidth == 0 || preview.getWidth() == 0 || preview.getHeight() == 0) {
            return;
        }
        boolean rotated = cameraRotation % 180 != 0;
        float contentRatio = rotated ? (float) previewHeight / previewWidth
                : (float) previewWidth / previewHeight;
        float width = preview.getWidth();
        float height = preview.getHeight();
        float viewRatio = width / height;
        float scale = previewZoom();
        Matrix matrix = new Matrix();
        matrix.setScale(scale * Math.max(1, contentRatio / viewRatio),
                scale * Math.max(1, viewRatio / contentRatio),
                width / 2, height / 2);
        preview.setTransform(matrix);
    }

    private void readFrame(byte[] bytes, Camera source) {
        if (source != camera || bytes == null) {
            return;
        }
        int width = previewWidth;
        int height = previewHeight;
        float zoom = previewZoom();
        worker.execute(() -> {
            QrDecoder.Scan decoded = decoder.frame(bytes, width, height, zoom);
            runOnUiThread(() -> {
                if (source != camera || !resumed || isFinishing()) {
                    return;
                }
                if (decoded != null && !decoded.texts.get(0).equals(previousCameraText)) {
                    previousCameraText = decoded.texts.get(0);
                    emptyFrames = 0;
                    showResult(decoded, 0);
                } else if (preview != null) {
                    if (previousCameraText != null) {
                        if (decoded != null) {
                            emptyFrames = 0;
                            if (!"移开当前二维码，再扫下一张".contentEquals(scanStatus.getText())) {
                                scanStatus.setText("移开当前二维码，再扫下一张");
                            }
                        } else if (++emptyFrames >= 4) {
                            previousCameraText = null;
                            scanStatus.setText(AIM);
                        }
                    }
                    preview.postDelayed(() -> {
                        if (source == camera) {
                            source.setOneShotPreviewCallback(this::readFrame);
                        }
                    }, 90);
                }
            });
        });
    }

    private void closeCamera() {
        Camera closing = camera;
        camera = null;
        if (closing != null) {
            updateTorch(false, false);
            zoomBadge.setVisibility(View.GONE);
            try {
                closing.setPreviewCallback(null);
                closing.stopPreview();
            } catch (RuntimeException ignored) {
            } finally {
                closing.release();
            }
        }
    }

    private LinearLayout newPage() {
        LinearLayout page = column();
        page.setBackgroundColor(PAPER);
        page.setPadding(dp(18), dp(16), dp(18), dp(16));
        return page;
    }

    private void header(LinearLayout page, String title, View action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        add(page, row, 0);
        TextView heading = text(title, 22, INK, true);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setMinHeight(dp(40));
        if (Build.VERSION.SDK_INT >= 28) {
            heading.setAccessibilityHeading(true);
        }
        row.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            LinearLayout.LayoutParams actionBox = new LinearLayout.LayoutParams(-2, -2);
            actionBox.setMarginStart(dp(8));
            row.addView(action, actionBox);
        }
    }

    private View imageImportAction() {
        RippleDrawable background = new RippleDrawable(ColorStateList.valueOf(0x193D50BD),
                null, shape(Color.WHITE, 12, Color.TRANSPARENT));
        View action;
        if (getResources().getConfiguration().fontScale > 1.35f) {
            ImageButton button = new ImageButton(this);
            button.setImageResource(R.drawable.ic_image);
            button.setImageTintList(ColorStateList.valueOf(MUTED));
            button.setPadding(dp(14), dp(14), dp(14), dp(14));
            button.setContentDescription(IMPORT_IMAGE);
            action = button;
        } else {
            android.widget.Button button = new android.widget.Button(this);
            button.setText(IMPORT_IMAGE);
            button.setTextColor(MUTED);
            button.setTextSize(14);
            button.setAllCaps(false);
            button.setLetterSpacing(0);
            button.setStateListAnimator(null);
            Drawable icon = getDrawable(R.drawable.ic_image).mutate();
            icon.setTint(MUTED);
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
            button.setCompoundDrawablePadding(dp(6));
            button.setPaddingRelative(dp(8), 0, dp(4), 0);
            button.setMinimumWidth(0);
            button.setMinWidth(0);
            action = button;
        }
        action.setMinimumHeight(dp(48));
        action.setBackground(background);
        if (Build.VERSION.SDK_INT >= 26) {
            action.setTooltipText(IMPORT_IMAGE);
        }
        action.setOnClickListener(view -> pickImage());
        return action;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout card = column();
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(shape(Color.WHITE, 22, LINE));
        return card;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        label.setGravity(Gravity.START);
        label.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return label;
    }

    private TextView selectable(String value) {
        TextView label = text(value, 17, INK, false);
        label.setTextIsSelectable(true);
        label.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        label.setLineSpacing(0, 1.4f);
        return label;
    }

    private TextView button(String title, boolean primary, Runnable action) {
        return button(title, primary, 0, action);
    }

    private TextView button(String title, boolean primary, int icon, Runnable action) {
        TextView view = styledButton(title, primary, icon);
        view.setOnClickListener(clicked -> action.run());
        return view;
    }

    private TextView styledButton(String title, boolean primary, int icon) {
        android.widget.Button view = new android.widget.Button(this);
        view.setText(title);
        int foreground = primary ? Color.WHITE : ACCENT;
        view.setTextColor(foreground);
        view.setTextSize(15);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setAllCaps(false);
        view.setLetterSpacing(0);
        view.setGravity(Gravity.CENTER_VERTICAL | (icon == 0 ? Gravity.CENTER_HORIZONTAL : Gravity.START));
        view.setMinHeight(dp(50));
        view.setMinimumHeight(dp(50));
        view.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        if (icon != 0) {
            Drawable glyph = getDrawable(icon).mutate();
            glyph.setTint(foreground);
            view.setCompoundDrawablesRelativeWithIntrinsicBounds(glyph, null, null, null);
            view.setCompoundDrawablePadding(dp(10));
        }
        view.setStateListAnimator(null);
        GradientDrawable fill = shape(primary ? ACCENT : PALE, 16, Color.TRANSPARENT);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x33FFFFFF : 0x243D50BD),
                fill, null));
        return view;
    }

    private void add(LinearLayout parent, View child, int marginTop) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(marginTop);
        parent.addView(child, layout);
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != Color.TRANSPARENT) {
            shape.setStroke(dp(1), stroke);
        }
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class ScanGuide extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF window = new RectF();

        ScanGuide() {
            super(MainActivity.this);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth() * .72f, getHeight() * .72f);
            float left = (getWidth() - size) / 2;
            float top = (getHeight() - size) * .5f;
            window.set(left, top, left + size, top + size);
            path.reset();
            path.setFillType(Path.FillType.EVEN_ODD);
            path.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
            path.addRoundRect(window, dp(10), dp(10), Path.Direction.CW);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x66121629);
            canvas.drawPath(path, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(MINT);
            paint.setStrokeWidth(dp(2.5f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            float arm = size * .12f;
            path.reset();
            for (int x : new int[]{1, -1}) {
                for (int y : new int[]{1, -1}) {
                    float cornerX = x > 0 ? window.left : window.right;
                    float cornerY = y > 0 ? window.top : window.bottom;
                    path.moveTo(cornerX, cornerY + y * arm);
                    path.lineTo(cornerX, cornerY);
                    path.lineTo(cornerX + x * arm, cornerY);
                }
            }
            canvas.drawPath(path, paint);
        }
    }
}
