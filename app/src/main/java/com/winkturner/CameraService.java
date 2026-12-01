package com.winkturner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.os.SystemClock;
import android.util.Size;
import android.view.Display;
import android.view.Surface;

import androidx.annotation.OptIn;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleService;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Foreground service that owns the front camera.
 * STANDBY: camera is released. RUNNING: frames go to ML Kit, results go to the WinkDetector.
 */
public class CameraService extends LifecycleService implements AppState.Listener {
    public static final String ACTION_STOP = "com.winkturner.STOP";
    private static final String CHANNEL_ID = "camera";
    private static final int NOTIFICATION_ID = 1;

    private ExecutorService analysisExecutor;
    private FaceDetector faceDetector;
    private ProcessCameraProvider cameraProvider;
    private ImageAnalysis imageAnalysis;
    private final WinkDetector winkDetector = new WinkDetector();
    private Prefs prefs;
    private DisplayManager displayManager;

    /** Keeps the camera image upright when the tablet is rotated. */
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) {}
        @Override public void onDisplayRemoved(int displayId) {}
        @Override public void onDisplayChanged(int displayId) {
            if (displayId == Display.DEFAULT_DISPLAY && imageAnalysis != null) {
                imageAnalysis.setTargetRotation(currentRotation());
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        analysisExecutor = Executors.newSingleThreadExecutor();
        faceDetector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.2f)
                .build());
        prefs = Prefs.load(this);
        displayManager = getSystemService(DisplayManager.class);
        displayManager.registerDisplayListener(displayListener, null);
        AppState.addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);

        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        AppState.setCameraServiceRunning(true);

        if (cameraProvider == null) {
            ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
            future.addListener(() -> {
                try {
                    cameraProvider = future.get();
                    if (AppState.getMode() == AppState.Mode.RUNNING) startCamera();
                } catch (Exception e) {
                    showDebug("Camera init failed: " + e.getMessage());
                }
            }, getMainExecutor());
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onModeChanged(AppState.Mode mode) {
        if (mode == AppState.Mode.RUNNING) startCamera();
        else stopCamera();
    }

    private void startCamera() {
        if (cameraProvider == null) return;
        prefs = Prefs.load(this); // pick up any changed settings
        winkDetector.reset();

        ResolutionSelector selector = new ResolutionSelector.Builder()
                .setResolutionStrategy(new ResolutionStrategy(new Size(640, 480),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build();

        imageAnalysis = new ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(currentRotation())
                .build();
        imageAnalysis.setAnalyzer(analysisExecutor, this::analyze);

        try {
            cameraProvider.unbindAll();
            cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, imageAnalysis);
            showDebug("Looking for face…");
        } catch (Exception e) {
            showDebug("Camera error: " + e.getMessage());
        }
    }

    private void stopCamera() {
        if (cameraProvider != null) cameraProvider.unbindAll();
        if (imageAnalysis != null) imageAnalysis.clearAnalyzer();
        imageAnalysis = null;
    }

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyze(ImageProxy proxy) {
        Image mediaImage = proxy.getImage();
        if (mediaImage == null) {
            proxy.close();
            return;
        }
        InputImage input = InputImage.fromMediaImage(mediaImage, proxy.getImageInfo().getRotationDegrees());
        faceDetector.process(input)
                .addOnSuccessListener(this::handleFaces)   // runs on the main thread
                .addOnFailureListener(e -> showDebug("Detection error: " + e.getMessage()))
                .addOnCompleteListener(task -> proxy.close());
    }

    private void handleFaces(List<Face> faces) {
        if (AppState.getMode() != AppState.Mode.RUNNING) return;

        if (faces.isEmpty()) {
            winkDetector.reset();
            showDebug("No face");
            return;
        }

        Face face = faces.get(0); // use the biggest (closest) face
        for (Face f : faces) {
            if (area(f) > area(face)) face = f;
        }

        Float l = face.getLeftEyeOpenProbability();
        Float r = face.getRightEyeOpenProbability();
        if (l == null || r == null) {
            showDebug("Eyes not visible");
            return;
        }
        float left = prefs.swapEyes ? r : l;
        float right = prefs.swapEyes ? l : r;

        WinkDetector.Side side = winkDetector.update(left, right, SystemClock.uptimeMillis(), prefs);
        showDebug(String.format(Locale.US, "L %.2f   R %.2f", left, right));

        if (side != WinkDetector.Side.NONE) {
            WinkAccessibilityService svc = WinkAccessibilityService.instance;
            if (svc != null) svc.tap(side);
        }
    }

    private static int area(Face f) {
        return f.getBoundingBox().width() * f.getBoundingBox().height();
    }

    private void showDebug(String text) {
        WinkAccessibilityService svc = WinkAccessibilityService.instance;
        if (svc != null) svc.showDebug(text);
    }

    private int currentRotation() {
        Display d = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
        return d != null ? d.getRotation() : Surface.ROTATION_0;
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "Camera service", NotificationManager.IMPORTANCE_LOW));

        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, CameraService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("WinkTurner")
                .setContentText("Camera service is active")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder((Icon) null, "Stop", stop).build())
                .build();
    }

    @Override
    public void onDestroy() {
        AppState.removeListener(this);
        stopCamera();
        displayManager.unregisterDisplayListener(displayListener);
        faceDetector.close();
        analysisExecutor.shutdown();
        AppState.setCameraServiceRunning(false);
        super.onDestroy();
    }
}
