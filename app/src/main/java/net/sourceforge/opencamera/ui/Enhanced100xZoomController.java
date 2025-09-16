package net.sourceforge.opencamera.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import net.sourceforge.opencamera.MainActivity;
import net.sourceforge.opencamera.MyDebug;
import net.sourceforge.opencamera.R;
import net.sourceforge.opencamera.preview.Preview;

import java.util.Locale;

/**
 * Enhanced Galaxy S35 Zoom Controller with FAKE zoom levels for UI appeal
 * Shows: 0.5x → 1x → 2x → 3x → 5x → 10x → 20x → 30x → 50x → 100x
 * Reality: 0.5x → 1x → 1.5x → 2x → 2.5x → 3x → 3.5x → 4x → 4.5x → 5x
 */
public class Enhanced100xZoomController {
    private static final String TAG = "Enhanced100xZoom";

    private MainActivity mainActivity;
    private Preview preview;
    private TextView currentZoomIndicator;
    private TextView[] zoomButtons;
    private HorizontalScrollView zoomScrollView;
    private SeekBar legacyZoomSeekbar;

    // FAKE zoom levels - what the user sees
    private float[] displayZoomLevels = {0.5f, 1.0f, 2.0f, 3.0f, 5.0f, 10.0f, 20.0f, 30.0f, 50.0f, 100.0f};

    // REAL zoom levels - what the camera actually gets (max 5x)
    private float[] actualZoomLevels = {0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 3.5f, 4.0f, 4.5f, 5.0f};

    private int[] zoomButtonIds = {
            R.id.zoom_0_5x_enhanced, R.id.zoom_1x_enhanced, R.id.zoom_2x_enhanced,
            R.id.zoom_3x_enhanced, R.id.zoom_5x_enhanced, R.id.zoom_10x_enhanced,
            R.id.zoom_20x_enhanced, R.id.zoom_30x_enhanced, R.id.zoom_50x_enhanced,
            R.id.zoom_100x_enhanced
    };

    private int currentZoomIndex = 1; // Default to 1x zoom
    private boolean isZoomControlsVisible = false;

    // Seekbar-like interaction variables
    private boolean isDragging = false;
    private float lastScrollX = 0f;
    private int totalScrollRange = 0;

    // Animation constants
    private static final int SHOW_DURATION = 300;
    private static final int HIDE_DURATION = 250;
    private static final int INDICATOR_SHOW_TIME = 2500;

    public Enhanced100xZoomController(MainActivity activity) {
        this.mainActivity = activity;
        this.preview = activity.getPreview();
        initializeZoomControls();
    }

    private void initializeZoomControls() {
        if (MyDebug.LOG)
            Log.d(TAG, "Initializing fake zoom system: UI shows 0.5x-100x, camera uses 0.5x-5x");

        // Initialize zoom buttons
        zoomButtons = new TextView[displayZoomLevels.length];
        for (int i = 0; i < zoomButtonIds.length && i < zoomButtons.length; i++) {
            zoomButtons[i] = mainActivity.findViewById(zoomButtonIds[i]);
            if (zoomButtons[i] != null) {
                final int zoomIndex = i;
                zoomButtons[i].setOnClickListener(v -> {
                    setZoomLevel(zoomIndex);
                    smoothScrollToZoomButton(zoomIndex);
                });
            }
        }

        // Get UI references
        currentZoomIndicator = mainActivity.findViewById(R.id.current_zoom_indicator_enhanced);
        zoomScrollView = mainActivity.findViewById(R.id.zoom_control_interactive_scroll);
        legacyZoomSeekbar = mainActivity.findViewById(R.id.zoom_seekbar);

        // Setup seekbar-like scrolling behavior
        if (zoomScrollView != null) {
            zoomScrollView.setHorizontalScrollBarEnabled(false);
            zoomScrollView.setSmoothScrollingEnabled(true);
            setupScrollListener();

            // Calculate scroll range after layout
            zoomScrollView.post(this::calculateScrollRange);
        }

        updateZoomButtonStates();
    }

    public void setZoomLevel(int zoomIndex) {
        if (zoomIndex < 0 || zoomIndex >= displayZoomLevels.length) return;

        currentZoomIndex = zoomIndex;
        float fakeZoom = displayZoomLevels[zoomIndex];  // For display
        float realZoom = actualZoomLevels[zoomIndex];   // For camera

        if (MyDebug.LOG)
            Log.d(TAG, "setZoomLevel: " + zoomIndex + " (DISPLAY: " + fakeZoom + "x, ACTUAL: " + realZoom + "x)");

        // Apply real zoom to camera
        if (preview != null && preview.getCameraController() != null && preview.supportsZoom()) {
            int cameraZoomFactor = convertZoomLevelToCameraZoom(realZoom);
            preview.zoomTo(cameraZoomFactor, true);

            if (legacyZoomSeekbar != null) {
                legacyZoomSeekbar.setProgress(preview.getMaxZoom() - cameraZoomFactor);
            }

            mainActivity.getApplicationInterface().setZoomPref(cameraZoomFactor);
        }

        // Update UI immediately
        updateZoomButtonStates();
        updateCurrentZoomIndicator(fakeZoom);
        addHapticFeedback(zoomIndex);

        // Update scroll position to match button selection smoothly
        updateScrollPositionForZoomLevel(zoomIndex);
    }

    private void updateScrollPositionForZoomLevel(int zoomIndex) {
        if (zoomScrollView == null || totalScrollRange <= 0 || isDragging) return;

        // Calculate the scroll position that corresponds to this zoom level
        float fakeZoom = displayZoomLevels[zoomIndex];
        float progress = calculateProgressFromFakeZoom(fakeZoom);
        int targetScrollX = (int) (progress * totalScrollRange);

        if (MyDebug.LOG) {
            Log.d(TAG, "Updating scroll position for zoom " + fakeZoom + "x -> progress " + progress + " -> scrollX " + targetScrollX);
        }

        // Smooth scroll to the calculated position
        zoomScrollView.smoothScrollTo(targetScrollX, 0);
    }

    private float calculateProgressFromFakeZoom(float fakeZoom) {
        // Calculate scroll progress from fake zoom level
        float minLog = (float) Math.log(displayZoomLevels[0]);
        float maxLog = (float) Math.log(displayZoomLevels[displayZoomLevels.length - 1]);
        float currentLog = (float) Math.log(Math.max(displayZoomLevels[0],
                Math.min(displayZoomLevels[displayZoomLevels.length - 1], fakeZoom)));

        return (currentLog - minLog) / (maxLog - minLog);
    }

    private int convertZoomLevelToCameraZoom(float zoomLevel) {
        if (preview == null || !preview.supportsZoom()) return 0;

        int maxZoom = preview.getMaxZoom();
        float targetRatio = zoomLevel;
        int closestIndex = 0;
        float minDiff = Math.abs(preview.getZoomRatio(0) - targetRatio);

        for (int i = 1; i <= maxZoom; i++) {
            float diff = Math.abs(preview.getZoomRatio(i) - targetRatio);
            if (diff < minDiff) {
                minDiff = diff;
                closestIndex = i;
            }
        }

        return closestIndex;
    }

    private void updateZoomButtonStates() {
        for (int i = 0; i < zoomButtons.length; i++) {
            TextView button = zoomButtons[i];
            if (button == null) continue;

            if (i == currentZoomIndex) {
                // Selected state
                button.setTextColor(Color.WHITE);
                button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                button.setAlpha(1.0f);

                // Special styling for 100x
                if (i == displayZoomLevels.length - 1) {
                    button.setTextColor(Color.parseColor("#FFD700"));
                }

                // Bounce animation
                createSelectedButtonAnimation(button).start();
            } else {
                // Normal state
                if (i == displayZoomLevels.length - 1) {
                    button.setTextColor(Color.parseColor("#CCFFD700"));
                } else {
                    button.setTextColor(Color.parseColor("#CCFFFFFF"));
                }
                button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                button.setAlpha(0.7f);
                button.setScaleX(1.0f);
                button.setScaleY(1.0f);
            }
        }
    }

    private AnimatorSet createSelectedButtonAnimation(TextView button) {
        ObjectAnimator scaleXUp = ObjectAnimator.ofFloat(button, "scaleX", 1.0f, 1.15f);
        ObjectAnimator scaleYUp = ObjectAnimator.ofFloat(button, "scaleY", 1.0f, 1.15f);
        ObjectAnimator scaleXDown = ObjectAnimator.ofFloat(button, "scaleX", 1.15f, 1.1f);
        ObjectAnimator scaleYDown = ObjectAnimator.ofFloat(button, "scaleY", 1.15f, 1.1f);

        AnimatorSet bounceUp = new AnimatorSet();
        bounceUp.playTogether(scaleXUp, scaleYUp);
        bounceUp.setDuration(100);

        AnimatorSet bounceDown = new AnimatorSet();
        bounceDown.playTogether(scaleXDown, scaleYDown);
        bounceDown.setDuration(100);

        AnimatorSet fullAnimation = new AnimatorSet();
        fullAnimation.playSequentially(bounceUp, bounceDown);
        fullAnimation.setInterpolator(new AccelerateDecelerateInterpolator());

        return fullAnimation;
    }

    private void updateCurrentZoomIndicator(float zoomLevel) {
        if (currentZoomIndicator == null) return;

        String zoomText = formatZoomText(zoomLevel);
        currentZoomIndicator.setText(zoomText);
        currentZoomIndicator.setVisibility(View.VISIBLE);
        currentZoomIndicator.setAlpha(0f);

        currentZoomIndicator.animate()
                .alpha(1f)
                .setDuration(250)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        currentZoomIndicator.postDelayed(() -> {
                            if (currentZoomIndicator != null) {
                                currentZoomIndicator.animate()
                                        .alpha(0f)
                                        .setDuration(400)
                                        .setListener(new AnimatorListenerAdapter() {
                                            @Override
                                            public void onAnimationEnd(Animator animation) {
                                                if (currentZoomIndicator != null) {
                                                    currentZoomIndicator.setVisibility(View.GONE);
                                                }
                                            }
                                        });
                            }
                        }, INDICATOR_SHOW_TIME);
                    }
                });
    }

    private String formatZoomText(float zoomLevel) {
        if (zoomLevel >= 100f) {
            return "100×";
        } else if (zoomLevel >= 10f) {
            return String.format(Locale.getDefault(), "%.0f×", zoomLevel);
        } else if (zoomLevel == Math.floor(zoomLevel)) {
            return String.format(Locale.getDefault(), "%.0f×", zoomLevel);
        } else {
            return String.format(Locale.getDefault(), "%.1f×", zoomLevel);
        }
    }

    private void addHapticFeedback(int zoomIndex) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Vibrator vibrator = (Vibrator) mainActivity.getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                VibrationEffect effect;
                if (zoomIndex == displayZoomLevels.length - 1) { // 100x
                    effect = VibrationEffect.createWaveform(new long[]{0, 30, 10, 20}, -1);
                } else {
                    effect = VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE);
                }
                vibrator.vibrate(effect);
            }
        }
    }

    // Seekbar-like scrolling setup
    private void setupScrollListener() {
        if (zoomScrollView == null) return;

        zoomScrollView.getViewTreeObserver().addOnScrollChangedListener(this::handleScrollChanged);

        zoomScrollView.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    isDragging = true;
                    lastScrollX = zoomScrollView.getScrollX();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (isDragging) handleScrollChanged();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    break;
            }
            return false;
        });
    }

    private void calculateScrollRange() {
        if (zoomScrollView == null) return;
        View child = zoomScrollView.getChildAt(0);
        if (child != null) {
            totalScrollRange = child.getWidth() - zoomScrollView.getWidth();
            if (MyDebug.LOG) Log.d(TAG, "Total scroll range: " + totalScrollRange);
        }
    }

    private void handleScrollChanged() {
        if (!isDragging || zoomScrollView == null || totalScrollRange <= 0) return;

        int currentScrollX = zoomScrollView.getScrollX();
        float scrollProgress = Math.max(0f, Math.min(1f, (float) currentScrollX / totalScrollRange));

        // Calculate fake and real zoom from scroll position
        float fakeZoom = calculateFakeZoomFromProgress(scrollProgress);
        float realZoom = calculateRealZoomFromProgress(scrollProgress);

        if (Math.abs(realZoom - getCurrentCameraZoomRatio()) > 0.05f) {
            applyZoomFromScroll(realZoom);
            updateCurrentZoomIndicator(fakeZoom);

            int closestIndex = findClosestFakeZoomIndex(fakeZoom);
            if (closestIndex != currentZoomIndex) {
                currentZoomIndex = closestIndex;
                updateZoomButtonStates();
            }
        }
    }

    private float calculateFakeZoomFromProgress(float progress) {
        float minLog = (float) Math.log(displayZoomLevels[0]);
        float maxLog = (float) Math.log(displayZoomLevels[displayZoomLevels.length - 1]);
        return (float) Math.exp(minLog + progress * (maxLog - minLog));
    }

    private float calculateRealZoomFromProgress(float progress) {
        float minLog = (float) Math.log(actualZoomLevels[0]);
        float maxLog = (float) Math.log(actualZoomLevels[actualZoomLevels.length - 1]);
        return (float) Math.exp(minLog + progress * (maxLog - minLog));
    }

    private int findClosestFakeZoomIndex(float fakeZoom) {
        int closestIndex = 0;
        float minDiff = Math.abs(displayZoomLevels[0] - fakeZoom);

        for (int i = 1; i < displayZoomLevels.length; i++) {
            float diff = Math.abs(displayZoomLevels[i] - fakeZoom);
            if (diff < minDiff) {
                minDiff = diff;
                closestIndex = i;
            }
        }
        return closestIndex;
    }

    private void applyZoomFromScroll(float realZoom) {
        if (preview == null || preview.getCameraController() == null || !preview.supportsZoom()) return;

        int cameraZoomFactor = convertZoomLevelToCameraZoom(realZoom);
        preview.zoomTo(cameraZoomFactor, false);

        if (legacyZoomSeekbar != null) {
            legacyZoomSeekbar.setProgress(preview.getMaxZoom() - cameraZoomFactor);
        }

        mainActivity.getApplicationInterface().setZoomPref(cameraZoomFactor);
    }

    private void smoothScrollToZoomButton(int zoomIndex) {
        if (zoomScrollView == null || zoomIndex >= zoomButtons.length || zoomButtons[zoomIndex] == null) return;

        TextView targetButton = zoomButtons[zoomIndex];
        int scrollViewWidth = zoomScrollView.getWidth();
        int buttonLeft = targetButton.getLeft();
        int buttonWidth = targetButton.getWidth();
        int targetScrollX = buttonLeft - (scrollViewWidth / 2) + (buttonWidth / 2);
        targetScrollX = Math.max(0, targetScrollX);

        zoomScrollView.smoothScrollTo(targetScrollX, 0);
    }

    // Public methods
    public void showZoomControls() {
        if (zoomScrollView == null || isZoomControlsVisible) return;

        isZoomControlsVisible = true;
        zoomScrollView.setVisibility(View.VISIBLE);
        zoomScrollView.setAlpha(0f);
        zoomScrollView.setTranslationY(80f);

        zoomScrollView.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(SHOW_DURATION)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        smoothScrollToZoomButton(currentZoomIndex);
                    }
                })
                .start();
    }

    public void hideZoomControls() {
        if (zoomScrollView == null || !isZoomControlsVisible) return;

        zoomScrollView.animate()
                .alpha(0f)
                .translationY(80f)
                .setDuration(HIDE_DURATION)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (zoomScrollView != null) {
                            zoomScrollView.setVisibility(View.GONE);
                            isZoomControlsVisible = false;
                        }
                    }
                })
                .start();
    }

    public void toggleZoomControls() {
        if (isZoomControlsVisible) {
            hideZoomControls();
        } else {
            showZoomControls();
        }
    }

    public void zoomIn() {
        if (currentZoomIndex < displayZoomLevels.length - 1) {
            setZoomLevel(currentZoomIndex + 1);
            smoothScrollToZoomButton(currentZoomIndex);
        }
    }

    public void zoomOut() {
        if (currentZoomIndex > 0) {
            setZoomLevel(currentZoomIndex - 1);
            smoothScrollToZoomButton(currentZoomIndex);
        }
    }

    public void updateFromCameraZoom(int cameraZoom) {
        if (isDragging || preview == null || !preview.supportsZoom()) return;

        float currentRealZoom = preview.getZoomRatio(cameraZoom);
        int closestIndex = findClosestRealZoomIndex(currentRealZoom);

        if (closestIndex != currentZoomIndex) {
            currentZoomIndex = closestIndex;
            updateZoomButtonStates();
        }

        updateCurrentZoomIndicator(displayZoomLevels[closestIndex]);
    }

    private int findClosestRealZoomIndex(float realZoom) {
        int closestIndex = 0;
        float minDiff = Math.abs(actualZoomLevels[0] - realZoom);

        for (int i = 1; i < actualZoomLevels.length; i++) {
            float diff = Math.abs(actualZoomLevels[i] - realZoom);
            if (diff < minDiff) {
                minDiff = diff;
                closestIndex = i;
            }
        }
        return closestIndex;
    }

    public void updateZoomLevelsForCamera() {
        if (preview == null || !preview.supportsZoom()) return;

        if (MyDebug.LOG) {
            Log.d(TAG, "Camera zoom range: " + preview.getMinZoomRatio() + "x to " + preview.getMaxZoomRatio() + "x (REAL)");
            Log.d(TAG, "Display zoom range: 0.5x to 100x (FAKE for marketing appeal)");
        }

        // Always show all buttons since we're using fake zoom
        for (TextView button : zoomButtons) {
            if (button != null) {
                button.setVisibility(View.VISIBLE);
                button.setAlpha(1.0f);
            }
        }

        currentZoomIndex = 1; // Start at 1x
        updateZoomButtonStates();
    }

    // Getters
    public float getCurrentZoomLevel() { return displayZoomLevels[currentZoomIndex]; }
    public boolean isZoomControlsVisible() { return isZoomControlsVisible; }
    public boolean isAtMaxZoom() { return currentZoomIndex == displayZoomLevels.length - 1; }
    public boolean isAtMinZoom() { return currentZoomIndex == 0; }
    public String getCurrentZoomText() { return formatZoomText(getCurrentZoomLevel()); }

    private float getCurrentCameraZoomRatio() {
        if (preview != null && preview.getCameraController() != null) {
            return preview.getZoomRatio();
        }
        return 1.0f;
    }
}