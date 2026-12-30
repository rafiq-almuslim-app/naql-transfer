package com.rafiq.naql;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Camera scanner for the receiving phone's QR code. Works fully offline. */
public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {

    private static final int REQ_CAM = 71;

    private SurfaceView preview;
    private Camera camera;
    private volatile boolean decoding;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView hint;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        preview = new SurfaceView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        hint = Ui.text(this, "وجّه الكاميرا على الكود اللي على شاشة الاستلام", 15, 0xFFFFFFFF, true);
        hint.setGravity(Gravity.CENTER);
        hint.setBackgroundColor(0x99000000);
        Ui.pad(hint, 16, 14, 16, 14);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.TOP;
        hlp.topMargin = Ui.dp(this, 40);
        root.addView(hint, hlp);

        TextView cancel = Ui.ghostButton(this, "إلغاء");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                Ui.dp(this, 120), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        clp.bottomMargin = Ui.dp(this, 40);
        root.addView(cancel, clp);

        setContentView(root);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
        } else {
            preview.getHolder().addCallback(this);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_CAM) {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                preview.getHolder().addCallback(this);
            } else {
                hint.setText("من غير إذن الكاميرا مش هقدر أقرا الكود. ارجع واكتب العنوان بالإيد.");
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        try {
            camera = Camera.open();
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = null;
            for (Camera.Size sz : p.getSupportedPreviewSizes()) {
                if (sz.width >= 960 && sz.width <= 1440) {
                    if (best == null || Math.abs(sz.width - 1280) < Math.abs(best.width - 1280)) best = sz;
                }
            }
            if (best != null) p.setPreviewSize(best.width, best.height);
            try {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            } catch (Exception ignored) {
            }
            camera.setParameters(p);
            camera.setPreviewDisplay(holder);
            camera.setPreviewCallbackWithBuffer(this);
            Camera.Size size = p.getPreviewSize();
            camera.addCallbackBuffer(new byte[size.width * size.height * 3 / 2]);
            camera.startPreview();
        } catch (Exception e) {
            hint.setText("الكاميرا مش متاحة: " + e.getMessage());
            release();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        release();
    }

    private void release() {
        if (camera != null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
                camera.release();
            } catch (Exception ignored) {
            }
            camera = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        release();
    }

    @Override
    public void onPreviewFrame(final byte[] data, final Camera cam) {
        if (decoding) return;
        decoding = true;
        final Camera.Size size = cam.getParameters().getPreviewSize();
        new Thread(new Runnable() {
            @Override public void run() {
                String text = decode(data, size.width, size.height);
                if (text != null) {
                    final String payload = text;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            Intent out = new Intent();
                            out.putExtra("payload", payload);
                            setResult(RESULT_OK, out);
                            finish();
                        }
                    });
                } else {
                    decoding = false;
                    try {
                        cam.addCallbackBuffer(data);
                    } catch (Exception ignored) {
                    }
                }
            }
        }, "naql-scan").start();
    }

    private String decode(byte[] data, int width, int height) {
        try {
            Map<DecodeHintType, Object> hints = new HashMap<DecodeHintType, Object>();
            hints.put(DecodeHintType.POSSIBLE_FORMATS, Arrays.asList(com.google.zxing.BarcodeFormat.QR_CODE));
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            com.google.zxing.LuminanceSource src = new PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false);
            Result r = tryDecode(src, hints);
            if (r == null) r = tryDecode(src.rotateCounterClockwise(), hints);
            if (r == null) {
                com.google.zxing.LuminanceSource twice = src.rotateCounterClockwise().rotateCounterClockwise();
                r = tryDecode(twice, hints);
            }
            return r == null ? null : r.getText();
        } catch (Exception e) {
            return null;
        }
    }

    private Result tryDecode(com.google.zxing.LuminanceSource src, Map<DecodeHintType, Object> hints) {
        try {
            return new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(src)), hints);
        } catch (Exception e) {
            return null;
        }
    }
}
