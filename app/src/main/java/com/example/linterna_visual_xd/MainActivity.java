package com.example.linterna_visual_xd;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.Locale;

public class MainActivity extends AppCompatActivity implements SensorEventListener {

    // UI
    private View root, circleView;
    private ProgressBar luxBar;
    private TextView luxValue, hysteresisLabel, umbralLabel;
    private SwitchMaterial autoSwitch;
    private Slider thresholdSeek;
    private Button torchButton;

    // Sensores / cámara
    private SensorManager sensorManager;
    private Sensor lightSensor;
    private CameraManager cameraManager;
    private String cameraIdWithFlash;

    // Estado
    private boolean torchOn = false;
    private boolean autoMode = true;
    private float threshold = 10f;   // configurable con el Slider
    private final float hysteresis = 5f; // fijo
    private long lastUpdateMs = 0;

    // Permisos (solo si algún dispositivo los exige)
    private final ActivityResultLauncher<String> camPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                // Si lo conceden, se volverá a evaluar automáticamente
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // ---- Referencias UI ----
        root = findViewById(R.id.main);
        circleView = findViewById(R.id.circleView);
        luxBar = findViewById(R.id.luxBar);
        luxValue = findViewById(R.id.luxValue);
        autoSwitch = findViewById(R.id.autoSwitch);
        thresholdSeek = findViewById(R.id.thresholdSeek);
        torchButton = findViewById(R.id.torchButton);
        hysteresisLabel = findViewById(R.id.hysteresisLabel);
        umbralLabel = findViewById(R.id.umbralLabel);

        if (hysteresisLabel != null) {
            hysteresisLabel.setText("Histéresis: " + (int) hysteresis + " lux");
        }
        if (umbralLabel != null) {
            umbralLabel.setText("Umbral");
        }

        // ---- Managers ----
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        lightSensor = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) : null;

        cameraManager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        cameraIdWithFlash = resolveCameraIdWithFlash(cameraManager);

        // ---- Switch Automático ----
        autoSwitch.setChecked(true);
        autoSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            autoMode = isChecked;
            torchButton.setVisibility(isChecked ? View.GONE : View.VISIBLE);
        });

        // ---- Slider (en lugar de SeekBar) ----
        thresholdSeek.addOnChangeListener((slider, value, fromUser) -> {
            threshold = value;
        });

        // ---- Botón Manual ----
        torchButton.setOnClickListener(v -> toggleTorch(!torchOn));
        torchButton.setVisibility(View.GONE); // Arranca en automático

        // ---- Fondo inicial del círculo ----
        if (circleView != null) {
            circleView.setBackgroundResource(R.drawable.circle_glow_off);
            circleView.setAlpha(0.35f);
            circleView.setScaleX(0.95f);
            circleView.setScaleY(0.95f);
            circleView.setElevation(0f);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        if (autoMode && torchOn) {
            toggleTorch(false);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float lux = event.values[0];

        // Evitar lecturas demasiado seguidas
        long now = System.currentTimeMillis();
        if (now - lastUpdateMs < 200) return;
        lastUpdateMs = now;

        // Actualizar UI
        int clamped = (int) Math.max(0, Math.min(1000, lux));
        if (luxBar != null) luxBar.setProgress(clamped);
        if (luxValue != null) luxValue.setText(String.format(Locale.US, "%d lux", clamped));

        // Lógica automática
        if (autoMode) {
            if (lux < threshold && !torchOn) {
                ensureCameraPermissionIfNeededAndToggle(true);
            } else if (lux > threshold + hysteresis && torchOn) {
                ensureCameraPermissionIfNeededAndToggle(false);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ---------- Helpers ----------

    private String resolveCameraIdWithFlash(CameraManager cm) {
        if (cm == null) return null;
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Boolean flash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) return id;
            }
        } catch (CameraAccessException e) {
            e.printStackTrace();
        }
        return null;
    }

    private void ensureCameraPermissionIfNeededAndToggle(boolean on) {
        if (requiresCameraPermission()) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                camPermissionLauncher.launch(Manifest.permission.CAMERA);
                return;
            }
        }
        toggleTorch(on);
    }

    private boolean requiresCameraPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU;
    }

    private void toggleTorch(boolean on) {
        if (cameraManager == null || cameraIdWithFlash == null) return;
        try {
            cameraManager.setTorchMode(cameraIdWithFlash, on);
            torchOn = on;

            // 🔆 Efecto visual del círculo
            if (circleView != null) {
                circleView.setBackgroundResource(on ? R.drawable.circle_glow_on : R.drawable.circle_glow_off);
                circleView.setElevation(on ? 18f : 0f);

                float targetAlpha = on ? 0.90f : 0.35f;
                float targetScale = on ? 1.00f : 0.95f;

                circleView.animate()
                        .alpha(targetAlpha)
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .setDuration(600)
                        .setInterpolator(new AccelerateDecelerateInterpolator())
                        .start();
            }

            if (!autoMode && torchButton != null) {
                torchButton.setText(on ? "Apagar Linterna" : "Encender Linterna");
            }

        } catch (CameraAccessException e) {
            e.printStackTrace();
        }
    }
}
