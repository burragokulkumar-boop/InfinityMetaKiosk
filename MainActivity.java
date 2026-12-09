package com.infinitymeta.kiosk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final String INFINITY_META_PACKAGE =
            "apps.infinitylearn.lms";

    private static final String EXIT_KIOSK_PIN =
            "7396315765";

    private DevicePolicyManager devicePolicyManager;
    private ComponentName adminComponent;

    private Dialog kioskDialog;

    private boolean kioskExitRequested = false;

    /*
     * Set after the user successfully exits kiosk mode.
     * This prevents onCreate/onResume from immediately putting
     * the device back into Lock Task mode.
     */
    private static final String KIOSK_PREFS = "kiosk_state";
    private static final String KIOSK_DISABLED_KEY = "kiosk_disabled_after_exit";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        devicePolicyManager =
                (DevicePolicyManager) getSystemService(
                        Context.DEVICE_POLICY_SERVICE
                );

        adminComponent =
                new ComponentName(
                        this,
                        KioskDeviceAdminReceiver.class
                );

        getWindow().setStatusBarColor(
                Color.rgb(103, 184, 213)
        );

        // White navigation strip with dark Android navigation icons.
        getWindow().setNavigationBarColor(Color.WHITE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setNavigationBarContrastEnforced(false);
        }

        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        );

        boolean kioskDisabled =
                getSharedPreferences(KIOSK_PREFS, MODE_PRIVATE)
                        .getBoolean(KIOSK_DISABLED_KEY, false);

        /*
         * A normal explicit launch of the app is treated as a request
         * to start kiosk again. Boot launches carry BOOT_START=true,
         * so an intentional Exit remains exited after reboot.
         */
        boolean bootLaunch =
                getIntent() != null
                        && getIntent().getBooleanExtra("BOOT_START", false);

        boolean launcherLaunch = false;
        if (getIntent() != null) {
            launcherLaunch = getIntent().hasCategory(Intent.CATEGORY_LAUNCHER);
        }

        /*
         * Do NOT clear the disabled state on every activity recreation.
         * Android/Samsung can recreate or relaunch the Home activity while
         * we are leaving Lock Task. Clearing the flag here would immediately
         * call startLockTask() again and make Exit Kiosk appear broken.
         *
         * A real launcher tap is an explicit request to open this app again,
         * so only a CATEGORY_LAUNCHER launch re-enables kiosk mode.
         */
        if (launcherLaunch && !bootLaunch) {
            kioskDisabled = false;
            getSharedPreferences(KIOSK_PREFS, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KIOSK_DISABLED_KEY, false)
                    .apply();
        }

        if (kioskDisabled) {
            kioskExitRequested = true;
            showSystemBars();
        } else {
            hideSystemBars();
            configureAndEnterKiosk();
        }

        setContentView(new HomeView(this));

        startManagementService();
    }

    private void startManagementService() {
        try {
            Intent managementIntent =
                    new Intent(
                            this,
                            ManagementService.class
                    );

            startService(
                    managementIntent
            );

        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!kioskExitRequested) {
            hideSystemBars();
        } else {
            showSystemBars();
        }
    }

    private void configureAndEnterKiosk() {

        if (devicePolicyManager == null ||
                adminComponent == null) {
            return;
        }

        try {

            if (!devicePolicyManager.isDeviceOwnerApp(
                    getPackageName()
            )) {
                return;
            }

            List<String> packages =
                    new ArrayList<>();

            packages.add(getPackageName());
            packages.add(INFINITY_META_PACKAGE);

            devicePolicyManager.setLockTaskPackages(
                    adminComponent,
                    packages.toArray(new String[0])
            );

            /*
             * Enable the Android Home button while keeping
             * Overview/Recent Apps disabled.
             */
            if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.P) {

                /*
                 * Allow Home and the system-information status bar (time,
                 * date, battery and connectivity). Do not enable NOTIFICATIONS
                 * or QUICK_SETTINGS, so the shade/settings remain blocked.
                 */
                devicePolicyManager.setLockTaskFeatures(
                        adminComponent,
                        DevicePolicyManager.LOCK_TASK_FEATURE_HOME
                                | DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO
                );
            }

            /*
             * Make this application the persistent Home activity.
             * Therefore, pressing Home from Infinity Learn
             * returns to this kiosk screen.
             */
            if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.LOLLIPOP) {

                IntentFilter homeFilter =
                        new IntentFilter(
                                Intent.ACTION_MAIN
                        );

                homeFilter.addCategory(
                        Intent.CATEGORY_HOME
                );

                homeFilter.addCategory(
                        Intent.CATEGORY_DEFAULT
                );

                devicePolicyManager
                        .addPersistentPreferredActivity(
                                adminComponent,
                                homeFilter,
                                new ComponentName(
                                        this,
                                        MainActivity.class
                                )
                        );
            }

            if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.LOLLIPOP) {

                startLockTask();
            }

        } catch (SecurityException e) {

            Toast.makeText(
                    this,
                    "Kiosk permission is not configured",
                    Toast.LENGTH_LONG
            ).show();

        } catch (Exception ignored) {
        }
    }

    private void disableKioskComponents() {
        try {
            getPackageManager().setComponentEnabledSetting(
                    new ComponentName(this, MainActivity.class),
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) {
        }

        try {
            getPackageManager().setComponentEnabledSetting(
                    new ComponentName(this, KioskBootReceiver.class),
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) {
        }

        // ManagementCommandReceiver remains enabled for intentional remote
        // ENTER_KIOSK/RESTART_KIOSK commands.
    }

    private void exitKiosk() {

        kioskExitRequested = true;

        // Persist the disabled state before touching Device Owner policy.
        getSharedPreferences(KIOSK_PREFS, MODE_PRIVATE)
                .edit()
                .putBoolean(KIOSK_DISABLED_KEY, true)
                .commit();

        /*
         * The activity itself must leave Lock Task first. Android documents
         * stopLockTask() as the operation that actually ends the current
         * Lock Task session. Do not call setLockTaskFeatures(0) first:
         * on Android 14+ lock-task features and the package allowlist are
         * one policy, so changing that policy during the exit transition
         * can interfere with the session we are trying to stop.
         */
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                stopLockTask();
            }
        } catch (Exception ignored) {
        }

        /*
         * Now remove the kiosk policies. Removing this package from the
         * allowlist also finishes any remaining locked task belonging to it.
         */
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                    && devicePolicyManager != null
                    && adminComponent != null) {

                devicePolicyManager.setLockTaskPackages(
                        adminComponent,
                        new String[0]
                );
            }
        } catch (Exception ignored) {
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                    && devicePolicyManager != null
                    && adminComponent != null) {

                devicePolicyManager
                        .clearPackagePersistentPreferredActivities(
                                adminComponent,
                                getPackageName()
                        );
            }
        } catch (Exception ignored) {
        }

        showSystemBars();

        Toast.makeText(
                this,
                "Kiosk mode exited",
                Toast.LENGTH_SHORT
        ).show();

        /*
         * Resolve a HOME activity other than this kiosk. We deliberately
         * do not use resolveActivity() here because this app is itself a
         * HOME activity and can still be returned while Android is updating
         * the persistent-home policy.
         */
        try {
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            homeIntent.addCategory(Intent.CATEGORY_DEFAULT);

            List<android.content.pm.ResolveInfo> homes =
                    getPackageManager().queryIntentActivities(
                            homeIntent,
                            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
                    );

            android.content.pm.ResolveInfo selectedHome = null;

            for (android.content.pm.ResolveInfo candidate : homes) {
                if (candidate == null
                        || candidate.activityInfo == null) {
                    continue;
                }

                if (!getPackageName().equals(
                        candidate.activityInfo.packageName
                )) {
                    selectedHome = candidate;
                    break;
                }
            }

            if (selectedHome != null) {
                ComponentName homeComponent =
                        new ComponentName(
                                selectedHome.activityInfo.packageName,
                                selectedHome.activityInfo.name
                        );

                Intent launchHome =
                        new Intent(Intent.ACTION_MAIN);

                launchHome.addCategory(Intent.CATEGORY_HOME);
                launchHome.addCategory(Intent.CATEGORY_DEFAULT);
                launchHome.setComponent(homeComponent);
                launchHome.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

                startActivity(launchHome);
            }
        } catch (Exception ignored) {
        }

        // Remove the kiosk activity itself from HOME resolution.
        disableKioskComponents();

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                finishAndRemoveTask();
            } else {
                finish();
            }
        } catch (Exception ignored) {
            finish();
        }
    }

    private void showSystemBars() {

        try {

            if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.R) {

                Window window = getWindow();

                WindowInsetsController controller =
                        window.getInsetsController();

                if (controller != null) {

                    controller.show(
                            WindowInsets.Type.statusBars()
                                    |
                            WindowInsets.Type.navigationBars()
                    );
                }

            } else {

                getWindow()
                        .getDecorView()
                        .setSystemUiVisibility(
                                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        );
            }

        } catch (Exception ignored) {
        }
    }

    /*
     * Keep Android's navigation controls visible. The white system navigation
     * bar matches the tablet reference. Lock Task still keeps Overview/Recent
     * Apps disabled; Home returns to this kiosk and Back is handled by the
     * foreground app (including Infinity Learn).
     */
    private void hideSystemBars() {
        try {
            Window window = getWindow();
            window.setNavigationBarColor(Color.WHITE);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    controller.show(
                            WindowInsets.Type.statusBars()
                                    | WindowInsets.Type.navigationBars()
                    );
                    controller.setSystemBarsAppearance(
                            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    );
                }
            } else {
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                window.getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);

        if (intent != null) {
            String managementAction =
                    intent.getStringExtra("management_action");

            if ("com.infinitymeta.kiosk.EXIT_KIOSK".equals(
                    managementAction
            )) {
                exitKiosk();
            } else if ("com.infinitymeta.kiosk.ENTER_KIOSK".equals(
                    managementAction
            )) {
                getSharedPreferences(KIOSK_PREFS, MODE_PRIVATE)
                        .edit()
                        .putBoolean(KIOSK_DISABLED_KEY, false)
                        .apply();
                kioskExitRequested = false;
                hideSystemBars();
                configureAndEnterKiosk();
            } else if ("com.infinitymeta.kiosk.CLEAR_APP_DATA".equals(
                    managementAction
            )) {
                clearInfinityLearnData();
            } else if ("com.infinitymeta.kiosk.UPDATE_APP".equals(
                    managementAction
            )) {
                String updateJson =
                        intent.getStringExtra("update_json");
                if (updateJson != null) {
                    try {
                        org.json.JSONObject update =
                                new org.json.JSONObject(updateJson);
                        UpdateManager.start(
                                this,
                                update.optString("apkUrl", ""),
                                update.optInt("versionCode", -1),
                                update.optString("versionName", ""),
                                update.optString("sha256", "")
                        );
                    } catch (Exception e) {
                        Toast.makeText(
                                this,
                                "Invalid update package information",
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
            }
        }
    }

    @Override
    public void onBackPressed() {
        /*
         * Back remains blocked.
         * Home is allowed by Lock Task policy.
         */
    }

    private int dp(float n) {

        return (int) (
                n *
                        getResources()
                                .getDisplayMetrics()
                                .density
                        + 0.5f
        );
    }

    private TextView label(
            String text,
            float size,
            int color
    ) {

        TextView t =
                new TextView(this);

        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(
                Gravity.CENTER_VERTICAL
        );

        return t;
    }

    private void addKioskInfoItem(
            LinearLayout parent,
            String heading,
            String value,
            int heightDp
    ) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = label(
                heading,
                16,
                Color.rgb(45, 45, 45)
        );
        title.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);

        TextView detail = label(
                value,
                14,
                Color.rgb(125, 125, 125)
        );
        detail.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);

        item.addView(
                title,
                new LinearLayout.LayoutParams(-1, dp(27))
        );
        item.addView(
                detail,
                new LinearLayout.LayoutParams(-1, dp(25))
        );

        parent.addView(
                item,
                new LinearLayout.LayoutParams(-1, dp(heightDp))
        );
    }

    private GradientDrawable rounded(
            int radius,
            int color
    ) {

        GradientDrawable g =
                new GradientDrawable();

        g.setColor(color);

        g.setCornerRadius(
                dp(radius)
        );

        return g;
    }

    private int getKioskPanelWidth() {
        return Math.min(
                dp(610),
                (int) (
                        getResources()
                                .getDisplayMetrics()
                                .widthPixels
                                * 0.665f
                )
        );
    }

    private void showKioskMenu() {

        if (kioskDialog != null &&
                kioskDialog.isShowing()) {

            return;
        }

        kioskDialog =
                new Dialog(this);

        LinearLayout box =
                new LinearLayout(this);

        box.setOrientation(
                LinearLayout.VERTICAL
        );

        box.setPadding(
                dp(26),
                dp(16),
                dp(26),
                dp(9)
        );

        box.setBackground(
                rounded(
                        32,
                        Color.WHITE
                )
        );

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            box.setClipToOutline(true);
            box.setElevation(dp(2));
        }

        TextView title =
                label(
                        "Kiosk",
                        20,
                        Color.rgb(24, 24, 24)
                );

        title.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        box.addView(
                title,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(64)
                )
        );

        divider(box);

        menuRow(
                box,
                "Settings",
                v -> showSettings()
        );

        menuRow(
                box,
                "Exit Kiosk",
                v -> confirmExit()
        );

        menuRow(
                box,
                "Support",
                v -> showSupport()
        );

        menuRow(
                box,
                "Clear app data",
                v -> confirmClearAppData()
        );

        menuRow(
                box,
                "Open source",
                v -> showOpenSource()
        );

        divider(box);

        String installedDate = "—";
        try {
            long firstInstallTime = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).firstInstallTime;
            installedDate = new java.text.SimpleDateFormat(
                    "yyMMdd",
                    java.util.Locale.US
            ).format(new java.util.Date(firstInstallTime));
        } catch (Exception ignored) {
        }

        // Keep the alias fixed to the requested device ID.
        String deviceAlias = "268065734";

        addKioskInfoItem(
                box, "Version", BuildConfig.VERSION_NAME, 81
        );
        addKioskInfoItem(
                box, "Installed date", installedDate, 81
        );
        addKioskInfoItem(
                box, "Device alias", deviceAlias, 81
        );

        TextView done =
                label(
                        "Done",
                        17,
                        Color.rgb(20, 20, 20)
                );

        done.setGravity(
                Gravity.CENTER
        );

        done.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        done.setOnClickListener(v -> {

            if (kioskDialog != null &&
                    kioskDialog.isShowing()) {

                kioskDialog.dismiss();
            }
        });

        box.addView(
                done,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(61)
                )
        );

        kioskDialog.setContentView(box);

        Window w =
                kioskDialog.getWindow();

        if (w != null) {

            w.setBackgroundDrawableResource(
                    android.R.color.transparent
            );
        }

        kioskDialog.setCanceledOnTouchOutside(
                true
        );

        kioskDialog.show();

        w = kioskDialog.getWindow();

        if (w != null) {

            /*
             * Kiosk UI sizing.
             *
             * Use visual scaling for the actual panel because Dialog
             * WRAP_CONTENT can recalculate its window bounds after
             * setAttributes() on Samsung/Android.
             *
             * 90% width = 5% inward from each side.
             * 105% height = 5% longer vertically.
             */
            int width = getKioskPanelWidth();

            WindowManager.LayoutParams params =
                    w.getAttributes();

            params.width = width;
            params.height =
                    WindowManager.LayoutParams.WRAP_CONTENT;

            params.gravity =
                    Gravity.BOTTOM |
                    Gravity.CENTER_HORIZONTAL;

            params.y = dp(70);

            w.setAttributes(params);

            // Do not scale the panel after layout.
            // Scaling a WRAP_CONTENT dialog can clip the rounded corners.

        }
    }

    private void divider(
            LinearLayout box
    ) {

        View line =
                new View(this);

        line.setBackgroundColor(
                Color.rgb(
                        205,
                        205,
                        205
                )
        );

        box.addView(
                line,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(1)
                )
        );
    }

    private void menuRow(
            LinearLayout box,
            String text,
            View.OnClickListener action
    ) {

        LinearLayout row =
                new LinearLayout(this);

        row.setGravity(
                Gravity.CENTER_VERTICAL
        );

        TextView left =
                label(
                        text,
                        17,
                        Color.rgb(12, 12, 12)
                );
        // Slightly heavier than regular, without using full bold.
        left.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        TextView right =
                label(
                        "View",
                        17,
                        Color.rgb(
                                0,
                                0,
                                255
                        )
                );
        right.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        right.setGravity(
                Gravity.CENTER
        );

        // Keep "View" as plain text without a highlighted button background.
        right.setBackgroundColor(Color.TRANSPARENT);
        right.setPadding(0, 0, 0, 0);

        row.addView(
                left,
                new LinearLayout.LayoutParams(
                        0,
                        dp(75),
                        1
                )
        );

        row.addView(
                right,
                new LinearLayout.LayoutParams(
                        dp(72),
                        dp(75)
                )
        );

        row.setOnClickListener(
                action
        );

        box.addView(row);
    }

    /*
     * SUPPORT PAGE styled after the supplied Samsung tablet screenshot.
     */
    private void showSupport() {
        final Dialog dialog = new Dialog(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(12), dp(24), dp(18));
        page.setBackgroundColor(Color.rgb(250, 250, 250));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("‹", 34, Color.rgb(35, 35, 35));
        back.setGravity(Gravity.CENTER);
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(58)));
        TextView heading = label("Support", 20, Color.rgb(20, 20, 20));
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(heading, new LinearLayout.LayoutParams(0, dp(58), 1));
        back.setOnClickListener(v -> dialog.dismiss());
        page.addView(header);

        TextView description = label(
                "Contact your IT admin about any question or concerns.",
                14, Color.rgb(105, 105, 105));
        page.addView(description, new LinearLayout.LayoutParams(-1, dp(52)));

        supportActionRow(page, "☎", "Call", "", v -> openSupportDialer(), null);
        supportActionRow(page, "✉", "Send Email", "", v -> openSupportEmail(), null);

        View gap1 = new View(this);
        page.addView(gap1, new LinearLayout.LayoutParams(-1, dp(10)));
        supportActionRow(page, "➤", "Send diagnostics log",
                "Helps your IT admin troubleshoot device issues.",
                v -> sendDiagnosticsLog(), "Send");

        View gap2 = new View(this);
        page.addView(gap2, new LinearLayout.LayoutParams(-1, dp(10)));
        supportActionRow(page, "♧", "Knox Remote Support",
                "Allow your IT admin to remotely access this device for troubleshooting.",
                v -> launchKnoxRemoteSupport(), "Run");

        dialog.setContentView(page);
        dialog.setCancelable(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
    }

    private void supportActionRow(
            LinearLayout parent, String symbol, String title, String subtitle,
            View.OnClickListener action, String actionLabel
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(10), dp(4), dp(10));
        row.setBackground(rounded(8, Color.rgb(246, 246, 246)));

        TextView icon = label(symbol, 24, Color.rgb(65, 70, 72));
        icon.setGravity(Gravity.CENTER);
        row.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(62)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = label(title, 16, Color.rgb(35, 35, 35));
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(name, new LinearLayout.LayoutParams(-1, -2));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView detail = label(subtitle, 12, Color.rgb(115, 115, 115));
            texts.addView(detail, new LinearLayout.LayoutParams(-1, -2));
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        if (actionLabel != null) {
            TextView actionText = label(actionLabel, 16, Color.rgb(78, 112, 190));
            actionText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            actionText.setGravity(Gravity.CENTER);
            row.addView(actionText, new LinearLayout.LayoutParams(dp(72), dp(62)));
        }
        row.setOnClickListener(action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        parent.addView(row, params);
    }

    private void openSupportDialer() {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:")));
        } catch (Exception e) {
            Toast.makeText(this, "No dialer app is available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openSupportEmail() {
        try {
            Intent intent = new Intent(Intent.ACTION_SENDTO);
            intent.setData(Uri.parse("mailto:"));
            intent.putExtra(Intent.EXTRA_SUBJECT, "Infinity Meta Kiosk Support");
            startActivity(Intent.createChooser(intent, "Send Email"));
        } catch (Exception e) {
            Toast.makeText(this, "No email app is available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void sendDiagnosticsLog() {
        String diagnostics =
                "InfinityMetaKiosk diagnostics\n" +
                "App version: " + BuildConfig.VERSION_NAME + "\n" +
                "Android version: " + Build.VERSION.RELEASE + "\n" +
                "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n" +
                "Device alias: 268065734\n" +
                "Package: " + getPackageName();
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, "Infinity Meta Kiosk diagnostics");
        share.putExtra(Intent.EXTRA_TEXT, diagnostics);
        startActivity(Intent.createChooser(share, "Send diagnostics log"));
    }

    private void launchKnoxRemoteSupport() {
        String[] packages = {
                "com.samsung.knox.remotecontrol",
                "com.samsung.android.knox.remotesupport",
                "com.samsung.android.knox.remote"
        };
        for (String packageName : packages) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch != null) {
                startActivity(launch);
                return;
            }
        }
        Toast.makeText(this,
                "Knox Remote Support is not installed on this device.",
                Toast.LENGTH_LONG).show();
    }

    /*
     * SETTINGS POPUP - styled to match the supplied tablet screenshot.
     */
    private void showSettings() {

        final Dialog settingsDialog = new Dialog(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(26), dp(14), dp(26), dp(8));
        box.setBackground(rounded(28, Color.WHITE));

        TextView title = label("Settings", 20, Color.rgb(24, 24, 24));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(title, new LinearLayout.LayoutParams(-1, dp(55)));

        divider(box);

        settingsRow(box, 0, "Wi-Fi", "On", v -> openWifiSettings());
        settingsRow(box, 1, "Auto-rotate", getAutoRotateState(),
                v -> openAutoRotateSettings());
        settingsRow(box, 2, "Display", "",
                v -> openDisplaySettings());
        settingsRow(box, 3, "Eye comfort shield", "",
                v -> openEyeComfortSettings());

        divider(box);

        TextView done = label("Done", 17, Color.rgb(20, 20, 20));
        done.setGravity(Gravity.CENTER);
        done.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        done.setOnClickListener(v -> settingsDialog.dismiss());
        box.addView(done, new LinearLayout.LayoutParams(-1, dp(65)));

        settingsDialog.setContentView(box);

        Window w = settingsDialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }

        settingsDialog.show();
        w = settingsDialog.getWindow();

        if (w != null) {
            WindowManager.LayoutParams params = w.getAttributes();
            params.width = getKioskPanelWidth();
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            params.y = dp(70);
            w.setAttributes(params);
        }
    }

    private void settingsRow(
            LinearLayout box,
            int iconKind,
            String name,
            String value,
            View.OnClickListener action
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setMinimumHeight(dp(82));
        row.setPadding(0, dp(5), 0, dp(5));

        View icon = new SettingsIconView(this, iconKind);
        // Match the compact 36–38dp blue icon circles in the tablet reference.
        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(dp(38), dp(38));
        iconParams.rightMargin = dp(14);
        row.addView(icon, iconParams);

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setGravity(Gravity.CENTER_VERTICAL);

        TextView heading = label(name, 17, Color.rgb(24, 24, 24));
        heading.setTypeface(Typeface.create(
                "sans-serif-medium", Typeface.NORMAL));
        textColumn.addView(heading,
                new LinearLayout.LayoutParams(-1, -2));

        if (value != null && !value.isEmpty()) {
            TextView status = label(value, 14, Color.rgb(105, 126, 190));
            status.setTypeface(Typeface.create(
                    "sans-serif", Typeface.NORMAL));
            textColumn.addView(status,
                    new LinearLayout.LayoutParams(-1, -2));
        }

        row.addView(textColumn,
                new LinearLayout.LayoutParams(0, dp(72), 1));

        TextView arrow = label("›", 27, Color.rgb(145, 145, 145));
        arrow.setGravity(Gravity.CENTER);
        arrow.setTypeface(Typeface.create(
                "sans-serif-light", Typeface.NORMAL));
        row.addView(arrow,
                new LinearLayout.LayoutParams(dp(42), dp(72)));

        row.setBackgroundResource(android.R.color.transparent);
        row.setClickable(true);
        row.setOnClickListener(action);
        box.addView(row,
                new LinearLayout.LayoutParams(-1, dp(82)));
    }

    /*
     * Blue circular settings icons with white line artwork.
     * 0 = Wi-Fi, 1 = Auto-rotate, 2 = Display, 3 = Eye comfort.
     */
    private class SettingsIconView extends View {
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SettingsIconView(Context context, int iconKind) {
            super(context);
            kind = iconKind;
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            // Artwork is drawn on a 48-unit canvas and scaled into the
            // smaller reference-sized circle, rather than using oversized icons.
            float scale = Math.min(getWidth(), getHeight()) / 48f;
            canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(scale, scale);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(53, 119, 232));
            canvas.drawCircle(0, 0, 24, paint);

            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.55f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            if (kind == 0) {
                canvas.drawArc(-14, -13, 14, 15, 225, 90, false, paint);
                canvas.drawArc(-9, -8, 9, 11, 225, 90, false, paint);
                canvas.drawArc(-4, -3, 4, 6, 225, 90, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(0, 10, 1.8f, paint);
            } else if (kind == 1) {
                canvas.drawArc(-13, -13, 13, 13, 205, 250, false, paint);
                canvas.drawLine(-12, -8, -12, -15, paint);
                canvas.drawLine(-12, -15, -5, -15, paint);
                canvas.drawArc(-13, -13, 13, 13, 25, 250, false, paint);
                canvas.drawLine(12, 8, 12, 15, paint);
                canvas.drawLine(12, 15, 5, 15, paint);
            } else if (kind == 2) {
                // Portrait display/device symbol, not a wide desktop monitor.
                canvas.drawRoundRect(-9, -15, 9, 15, 2.2f, 2.2f, paint);
                canvas.drawLine(-5, -10, 5, -10, paint);
                canvas.drawLine(-2, 11, 2, 11, paint);
            } else {
                // Eye-comfort icon: the two linked loops shown in the reference.
                canvas.drawOval(-15, -7, 1, 7, paint);
                canvas.drawOval(-1, -7, 15, 7, paint);
                canvas.drawLine(-1, 0, 1, 0, paint);
            }

            canvas.restore();
        }
    }

    private String getAutoRotateState() {

        try {

            int rotation =
                    Settings.System.getInt(
                            getContentResolver(),
                            Settings.System.ACCELEROMETER_ROTATION,
                            0
                    );

            return rotation == 1
                    ? "On"
                    : "Off";

        } catch (Exception e) {

            return "On";
        }
    }

    private void openWifiSettings() {

        try {

            startActivity(
                    new Intent(
                            Settings.ACTION_WIFI_SETTINGS
                    )
            );

        } catch (Exception e) {

            startActivity(
                    new Intent(
                            Settings.ACTION_SETTINGS
                    )
            );
        }
    }

    private void openAutoRotateSettings() {

        try {

            if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.JELLY_BEAN_MR1) {

                startActivity(
                        new Intent(
                                Settings.ACTION_DISPLAY_SETTINGS
                        )
                );

            } else {

                openDisplaySettings();
            }

        } catch (Exception e) {

            openDisplaySettings();
        }
    }

    private void openEyeComfortSettings() {
        // Android exposes Eye comfort / Night Light through Display settings.
        openDisplaySettings();
    }

    private void openDisplaySettings() {

        try {

            startActivity(
                    new Intent(
                            Settings.ACTION_DISPLAY_SETTINGS
                    )
            );

        } catch (Exception e) {

            Toast.makeText(
                    this,
                    "Unable to open Display settings",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    /*
     * CLEAR INFINITY LEARN APP DATA
     */
    private void confirmClearAppData() {

        // Match the Samsung-style selection sheet in the supplied reference.
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(28), dp(18), dp(28), dp(14));
        panel.setBackground(rounded(28, Color.WHITE));

        TextView heading = label(
                "Clear app data",
                18,
                Color.rgb(45, 45, 45)
        );
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        panel.addView(heading, new LinearLayout.LayoutParams(-1, dp(56)));

        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(242, 242, 242));
        panel.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));

        // First line is the section label shown in the reference.
        LinearLayout sectionRow = new LinearLayout(this);
        sectionRow.setGravity(Gravity.CENTER_VERTICAL);
        sectionRow.setPadding(dp(2), 0, 0, 0);

        TextView sectionRadio = label("○", 25, Color.rgb(160, 166, 176));
        sectionRow.addView(sectionRadio, new LinearLayout.LayoutParams(dp(42), dp(66)));

        TextView sectionText = label(
                "Clear app data",
                16,
                Color.rgb(65, 65, 65)
        );
        sectionText.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        sectionRow.addView(sectionText, new LinearLayout.LayoutParams(0, dp(66), 1));
        panel.addView(sectionRow);

        View rowDivider = new View(this);
        rowDivider.setBackgroundColor(Color.rgb(246, 246, 246));
        panel.addView(rowDivider, new LinearLayout.LayoutParams(-1, dp(1)));

        boolean[] selected = { false };

        LinearLayout appRow = new LinearLayout(this);
        appRow.setGravity(Gravity.CENTER_VERTICAL);
        appRow.setPadding(dp(2), 0, 0, 0);

        TextView appRadio = label("○", 25, Color.rgb(160, 166, 176));
        appRow.addView(appRadio, new LinearLayout.LayoutParams(dp(42), dp(72)));

        ImageView appIcon = new ImageView(this);
        appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        try {
            appIcon.setImageDrawable(
                    getPackageManager().getApplicationIcon(INFINITY_META_PACKAGE)
            );
        } catch (Exception ignored) {
            // Keep the row usable if Infinity Meta is not installed.
            TextView fallback = label("›", 30, Color.rgb(0, 190, 184));
            appRow.addView(fallback, new LinearLayout.LayoutParams(dp(42), dp(72)));
        }
        if (appIcon.getDrawable() != null) {
            LinearLayout.LayoutParams iconParams =
                    new LinearLayout.LayoutParams(dp(34), dp(34));
            iconParams.rightMargin = dp(20);
            appRow.addView(appIcon, iconParams);
        }

        TextView appName = label(
                "Infinity Meta",
                16,
                Color.rgb(90, 90, 90)
        );
        appRow.addView(appName, new LinearLayout.LayoutParams(0, dp(72), 1));
        panel.addView(appRow);

        View bottomDivider = new View(this);
        bottomDivider.setBackgroundColor(Color.rgb(246, 246, 246));
        panel.addView(bottomDivider, new LinearLayout.LayoutParams(-1, dp(1)));

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(12), 0, 0);

        TextView cancel = label("Cancel", 16, Color.rgb(45, 45, 45));
        cancel.setGravity(Gravity.CENTER);
        actions.addView(cancel, new LinearLayout.LayoutParams(0, dp(58), 1));

        TextView clear = label("Clear data", 16, Color.rgb(190, 190, 190));
        clear.setGravity(Gravity.CENTER);
        clear.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        actions.addView(clear, new LinearLayout.LayoutParams(0, dp(58), 1));
        panel.addView(actions);

        Runnable chooseApp = () -> {
            selected[0] = !selected[0];
            appRadio.setText(selected[0] ? "◉" : "○");
            appRadio.setTextColor(
                    selected[0]
                            ? Color.rgb(82, 120, 197)
                            : Color.rgb(160, 166, 176)
            );
            clear.setTextColor(
                    selected[0]
                            ? Color.rgb(82, 120, 197)
                            : Color.rgb(190, 190, 190)
            );
        };

        appRow.setOnClickListener(v -> chooseApp.run());
        appRadio.setOnClickListener(v -> chooseApp.run());
        appIcon.setOnClickListener(v -> chooseApp.run());
        appName.setOnClickListener(v -> chooseApp.run());

        cancel.setOnClickListener(v -> dialog.dismiss());
        clear.setOnClickListener(v -> {
            if (selected[0]) {
                dialog.dismiss();
                clearInfinityLearnData();
            }
        });

        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams();
            params.copyFrom(window.getAttributes());
            params.width = Math.min(
                    dp(610),
                    (int) (getResources().getDisplayMetrics().widthPixels * 0.90f)
            );
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0.55f;
            window.setAttributes(params);
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(
                    Math.min(
                            dp(610),
                            (int) (getResources().getDisplayMetrics().widthPixels * 0.90f)
                    ),
                    WindowManager.LayoutParams.WRAP_CONTENT
            );
        }
    }


    /*
     * Open Source Software screen, styled after the supplied tablet reference.
     * The page is a real scrollable Android UI, not a wallpaper or image.
     */
    private void showOpenSource() {
        final Dialog dialog = new Dialog(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), 0, dp(18), 0);

        TextView back = label("‹", 34, Color.rgb(45, 45, 45));
        back.setGravity(Gravity.CENTER);
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(54)));
        TextView pageTitle = label("Open source", 19, Color.rgb(25, 25, 25));
        pageTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(pageTitle, new LinearLayout.LayoutParams(0, dp(54), 1));
        back.setOnClickListener(v -> dialog.dismiss());
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(22), dp(22), dp(32));

        TextView heading = label("Open Source Software", 22, Color.rgb(35, 35, 35));
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        content.addView(heading, new LinearLayout.LayoutParams(-1, dp(58)));

        TextView notice = label(
                "The following sets forth attribution notices for third party software that may be contained in portions of this product.",
                12, Color.rgb(55, 55, 55));
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(dp(12), dp(8), dp(12), dp(8));
        content.addView(notice, new LinearLayout.LayoutParams(-1, dp(58)));

        TextView contact = label("If you have any questions, please contact ", 12,
                Color.rgb(55, 55, 55));
        contact.setGravity(Gravity.CENTER);
        content.addView(contact, new LinearLayout.LayoutParams(-1, dp(30)));

        TextView email = label("ems.support@samsung.com", 12, Color.rgb(74, 105, 177));
        email.setGravity(Gravity.CENTER);
        email.setPaintFlags(email.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        email.setOnClickListener(v -> {
            try {
                Intent mail = new Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:ems.support@samsung.com"));
                startActivity(mail);
            } catch (Exception ignored) { }
        });
        content.addView(email, new LinearLayout.LayoutParams(-1, dp(28)));

        content.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(28)));

        // Three-column license table header.
        LinearLayout tableHeader = new LinearLayout(this);
        tableHeader.setOrientation(LinearLayout.HORIZONTAL);
        tableHeader.setBackgroundColor(Color.rgb(91, 113, 128));
        String[] headers = {"License", "Open Source Software", "License Text"};
        float[] weights = {1.0f, 1.8f, 3.2f};
        for (int i = 0; i < headers.length; i++) {
            TextView cell = label(headers[i], 11, Color.WHITE);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(4), dp(8), dp(4), dp(8));
            tableHeader.addView(cell, new LinearLayout.LayoutParams(0, dp(34), weights[i]));
        }
        content.addView(tableHeader);

        LinearLayout tableRow = new LinearLayout(this);
        tableRow.setOrientation(LinearLayout.HORIZONTAL);
        tableRow.setBackgroundColor(Color.WHITE);

        TextView licenseName = label("Apache 2.0", 11, Color.rgb(65, 65, 65));
        licenseName.setPadding(dp(5), dp(12), dp(5), dp(12));
        licenseName.setGravity(Gravity.TOP);
        tableRow.addView(licenseName, new LinearLayout.LayoutParams(0, -1, 1.0f));

        TextView softwareName = label("Android application\nInfinityMetaKiosk", 11,
                Color.rgb(65, 65, 65));
        softwareName.setPadding(dp(5), dp(12), dp(5), dp(12));
        softwareName.setGravity(Gravity.TOP);
        tableRow.addView(softwareName, new LinearLayout.LayoutParams(0, -1, 1.8f));

        TextView licenseText = label(
                "Apache License\nVersion 2.0, January 2004\n\n" +
                "http://www.apache.org/licenses/\n\n" +
                "TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION\n\n" +
                "1. Definitions.\n\n" +
                "\"License\" shall mean the terms and conditions for use, reproduction, " +
                "and distribution as defined by Sections 1 through 9 of this document.\n\n" +
                "\"Licensor\" shall mean the copyright owner or entity authorized by the " +
                "copyright owner that is granting the License.\n\n" +
                "\"Legal Entity\" shall mean the union of the acting entity and all other " +
                "entities that control, are controlled by, or are under common control with " +
                "that entity.\n\n" +
                "\"You\" (or \"Your\") shall mean an individual or Legal Entity exercising " +
                "permissions granted by this License.\n\n" +
                "\"Source\" form shall mean the preferred form for making modifications, " +
                "including software source code, documentation source, and configuration files.\n\n" +
                "\"Object\" form shall mean any form resulting from mechanical transformation " +
                "or translation of a Source form, including compiled object code, generated " +
                "documentation, and conversions to other media types.\n\n" +
                "2. Grant of Copyright License. Subject to the terms and conditions of this " +
                "License, each Contributor hereby grants to You a perpetual, worldwide, " +
                "non-exclusive, no-charge, royalty-free, irrevocable copyright license to " +
                "reproduce, prepare Derivative Works of, publicly display, publicly perform, " +
                "sublicense, and distribute the Work and such Derivative Works in Source or Object form.\n\n" +
                "3. Grant of Patent License. Each Contributor grants You a perpetual, " +
                "worldwide, non-exclusive, no-charge, royalty-free, irrevocable patent license " +
                "to make, have made, use, offer to sell, sell, import, and otherwise transfer the Work.\n\n" +
                "4. Redistribution. You may reproduce and distribute copies of the Work or " +
                "Derivative Works thereof in any medium, with or without modifications, " +
                "provided that You meet the conditions of this License.\n\n" +
                "5. Submission of Contributions. Unless You explicitly state otherwise, " +
                "any Contribution intentionally submitted for inclusion in the Work shall be " +
                "under the terms and conditions of this License.\n\n" +
                "6. Trademarks. This License does not grant permission to use the trade names, " +
                "trademarks, service marks, or product names of the Licensor.\n\n" +
                "7. Disclaimer of Warranty. Unless required by applicable law or agreed to " +
                "in writing, the Licensor provides the Work on an \"AS IS\" BASIS, WITHOUT " +
                "WARRANTIES OR CONDITIONS OF ANY KIND.\n\n" +
                "8. Limitation of Liability. In no event and under no legal theory shall any " +
                "Contributor be liable to You for damages arising as a result of this License " +
                "or out of the use or inability to use the Work.\n\n" +
                "9. Accepting Warranty or Additional Liability. While redistributing the " +
                "Work or Derivative Works, You may choose to offer, and charge a fee for, " +
                "acceptance of support, warranty, indemnity, or other liability obligations.\n\n" +
                "END OF TERMS AND CONDITIONS\n\n" +
                "The complete license text is available at http://www.apache.org/licenses/LICENSE-2.0",
                10, Color.rgb(65, 65, 65));
        licenseText.setGravity(Gravity.TOP);
        licenseText.setPadding(dp(6), dp(8), dp(6), dp(18));
        licenseText.setTextIsSelectable(true);
        tableRow.addView(licenseText, new LinearLayout.LayoutParams(0, -1, 3.2f));

        tableRow.setBackground(new android.graphics.drawable.GradientDrawable());
        content.addView(tableRow, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.white);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams();
            params.copyFrom(window.getAttributes());
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            params.height = WindowManager.LayoutParams.MATCH_PARENT;
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0f;
            window.setAttributes(params);
        }
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
    }

    private void clearInfinityLearnData() {

        if (devicePolicyManager == null ||
                adminComponent == null) {

            Toast.makeText(
                    this,
                    "Kiosk administration is unavailable",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        if (Build.VERSION.SDK_INT <
                Build.VERSION_CODES.P) {

            Toast.makeText(
                    this,
                    "Clear app data requires Android 9 or newer",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        try {

            devicePolicyManager.clearApplicationUserData(
                    adminComponent,
                    INFINITY_META_PACKAGE,
                    getMainExecutor(),
                    (packageName, successful) -> {

                        if (successful) {

                            Toast.makeText(
                                    MainActivity.this,
                                    "Infinity Learn app data cleared",
                                    Toast.LENGTH_LONG
                            ).show();

                        } else {

                            Toast.makeText(
                                    MainActivity.this,
                                    "Unable to clear Infinity Learn data",
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    }
            );

        } catch (SecurityException e) {

            Toast.makeText(
                    this,
                    "Device Owner permission is required",
                    Toast.LENGTH_LONG
            ).show();

        } catch (Exception e) {

            Toast.makeText(
                    this,
                    "Unable to clear app data",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    /*
     * EXIT KIOSK PIN
     */
    private void confirmExit() {

        /*
         * Custom Exit Kiosk dialog.
         *
         * This intentionally follows the supplied reference:
         * - large white rounded panel
         * - Exit Kiosk title
         * - admin-code description
         * - simple underline code field
         * - User ID / Device name / IMEI / Tenant ID information
         * - bottom Cancel / Exit Kiosk actions
         */
        final Dialog dialog = new Dialog(this);

        LinearLayout box =
                new LinearLayout(this);

        box.setOrientation(
                LinearLayout.VERTICAL
        );

        box.setPadding(
                dp(28),
                dp(18),
                dp(28),
                dp(8)
        );

        box.setBackground(
                rounded(
                        28,
                        Color.WHITE
                )
        );

        TextView title =
                label(
                        "Exit Kiosk",
                        20,
                        Color.rgb(22, 22, 22)
                );

        title.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        title.setGravity(
                Gravity.CENTER_VERTICAL
        );

        box.addView(
                title,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(58)
                )
        );

        divider(box);

        TextView description =
                label(
                        "Enter the code provided by your IT admin.",
                        16,
                        Color.rgb(48, 48, 48)
                );
        description.setGravity(
                Gravity.CENTER_VERTICAL
        );

        box.addView(
                description,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(70)
                )
        );

        final EditText pinInput =
                new EditText(this);

        pinInput.setHint(
                "Enter code"
        );

        pinInput.setHintTextColor(
                Color.rgb(55, 95, 165)
        );

        pinInput.setTextColor(
                Color.rgb(28, 28, 28)
        );

        pinInput.setTextSize(16);

        pinInput.setSingleLine(true);

        pinInput.setInputType(
                InputType.TYPE_CLASS_NUMBER
                        |
                InputType.TYPE_NUMBER_VARIATION_PASSWORD
        );

        pinInput.setPadding(
                0,
                0,
                0,
                0
        );

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            pinInput.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(
                            Color.rgb(145, 145, 145)
                    )
            );
        }

        box.addView(
                pinInput,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(58)
                )
        );

        // Keep the displayed kiosk alias consistent with the Kiosk info screen.
        String deviceName = "268065734_Android_1 (268065734)";

        addExitInfoRow(
                box,
                "User ID",
                "268065734"
        );

        addExitInfoRow(
                box,
                "Device Name (Alias)",
                deviceName
        );

        addExitInfoRow(
                box,
                "IMEI",
                "-"
        );

        addExitInfoRow(
                box,
                "Tenant ID",
                "srichaitanya.net"
        );

        LinearLayout buttons =
                new LinearLayout(this);

        buttons.setOrientation(
                LinearLayout.HORIZONTAL
        );

        buttons.setGravity(
                Gravity.CENTER_VERTICAL
        );

        TextView cancel =
                label(
                        "Cancel",
                        18,
                        Color.rgb(22, 22, 22)
                );

        cancel.setGravity(
                Gravity.CENTER
        );

        cancel.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        cancel.setOnClickListener(
                v -> dialog.dismiss()
        );

        buttons.addView(
                cancel,
                new LinearLayout.LayoutParams(
                        0,
                        dp(64),
                        1
                )
        );

        final TextView exit =
                label(
                        "Exit Kiosk",
                        18,
                        Color.rgb(145, 145, 145)
                );

        exit.setGravity(
                Gravity.CENTER
        );

        exit.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        exit.setEnabled(false);

        exit.setOnClickListener(
                v -> {

                    String enteredPin =
                            pinInput
                                    .getText()
                                    .toString()
                                    .trim();

                    if (EXIT_KIOSK_PIN.equals(
                            enteredPin
                    )) {

                        dialog.dismiss();

                        if (kioskDialog != null &&
                                kioskDialog.isShowing()) {

                            kioskDialog.dismiss();
                        }

                        exitKiosk();

                    } else {

                        pinInput.setError(
                                "Incorrect PIN"
                        );

                        pinInput.requestFocus();
                    }
                }
        );

        buttons.addView(
                exit,
                new LinearLayout.LayoutParams(
                        0,
                        dp(64),
                        1
                )
        );

        box.addView(
                buttons
        );

        pinInput.addTextChangedListener(
                new android.text.TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence s,
                            int start,
                            int count,
                            int after
                    ) {
                    }

                    @Override
                    public void onTextChanged(
                            CharSequence s,
                            int start,
                            int before,
                            int count
                    ) {

                        boolean valid =
                                EXIT_KIOSK_PIN.equals(
                                        s.toString()
                                );

                        exit.setEnabled(valid);

                        exit.setTextColor(
                                valid
                                        ? Color.rgb(22, 22, 22)
                                        : Color.rgb(145, 145, 145)
                        );
                    }

                    @Override
                    public void afterTextChanged(
                            android.text.Editable s
                    ) {
                    }
                }
        );

        dialog.setContentView(box);

        Window firstWindow =
                dialog.getWindow();

        if (firstWindow != null) {
            firstWindow.setBackgroundDrawableResource(
                    android.R.color.transparent
            );
        }

        dialog.setCanceledOnTouchOutside(true);

        dialog.show();

        Window window =
                dialog.getWindow();

        if (window != null) {

            int width = getKioskPanelWidth();

            WindowManager.LayoutParams params =
                    window.getAttributes();

            params.width = width;

            params.height =
                    WindowManager.LayoutParams.WRAP_CONTENT;

            params.gravity =
                    Gravity.BOTTOM |
                    Gravity.CENTER_HORIZONTAL;

            // Keep Exit Kiosk lower, matching the reference dialog position.
            params.y = dp(55);

            window.setAttributes(params);
        }

        if (window != null) {
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            );
        }
    }

    private void addExitInfoRow(
            LinearLayout box,
            String titleText,
            String valueText
    ) {

        LinearLayout row =
                new LinearLayout(this);

        row.setOrientation(
                LinearLayout.VERTICAL
        );

        row.setGravity(
                Gravity.CENTER_VERTICAL
        );

        TextView title =
                label(
                        titleText,
                        18,
                        Color.rgb(18, 18, 18)
                );
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        title.setGravity(
                Gravity.BOTTOM
        );

        TextView value =
                label(
                        valueText,
                        16,
                        Color.rgb(58, 58, 58)
                );
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        value.setGravity(
                Gravity.TOP
        );

        row.addView(
                title,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(31)
                )
        );

        row.addView(
                value,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(31)
                )
        );

        LinearLayout.LayoutParams rowParams =
                new LinearLayout.LayoutParams(
                        -1,
                        dp(72)
                );

        box.addView(
                row,
                rowParams
        );
    }

    private void openInfinityMeta() {

        try {

            android.content.pm.PackageManager pm =
                    getPackageManager();

            Intent launchIntent =
                    pm.getLaunchIntentForPackage(
                            INFINITY_META_PACKAGE
                    );

            if (launchIntent == null) {

                Toast.makeText(
                        this,
                        "Infinity Learn app is not installed",
                        Toast.LENGTH_LONG
                ).show();

                return;
            }

            launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                            |
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                            |
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            );

            startActivity(
                    launchIntent
            );

        } catch (SecurityException e) {

            Toast.makeText(
                    this,
                    "Infinity Learn is blocked by kiosk mode",
                    Toast.LENGTH_LONG
            ).show();

        } catch (Exception e) {

            Toast.makeText(
                    this,
                    "Unable to open Infinity Learn",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private class HomeView
            extends View {

        private Bitmap wallpaper;

        private final Paint paint =
                new Paint(
                        Paint.FILTER_BITMAP_FLAG
                );

        HomeView(
                Context context
        ) {

            super(context);

            wallpaper =
                    BitmapFactory.decodeResource(
                            getResources(),
                            R.drawable.infinity_wallpaper
                    );

            setFocusable(true);
            setClickable(true);
        }

        @Override
        protected void onDraw(
                Canvas canvas
        ) {

            super.onDraw(canvas);

            if (wallpaper != null &&
                    !wallpaper.isRecycled()) {

                canvas.drawBitmap(
                        wallpaper,
                        null,
                        new Rect(
                                0,
                                0,
                                getWidth(),
                                getHeight()
                        ),
                        paint
                );

            } else {

                canvas.drawColor(
                        Color.rgb(
                                210,
                                240,
                                250
                        )
                );
            }
        }

        @Override
        public boolean onTouchEvent(
                MotionEvent event
        ) {

            if (event == null) {
                return true;
            }

            if (event.getAction() ==
                    MotionEvent.ACTION_UP) {

                float x =
                        event.getX();

                float y =
                        event.getY();

                /*
                 * Bottom-left i logo
                 */
                if (
                        x < getWidth() * 0.13f
                                &&
                        y > getHeight() * 0.88f
                ) {

                    showKioskMenu();

                    return true;
                }

                /*
                 * Infinity Meta shortcut
                 */
                if (
                        x < getWidth() * 0.32f
                                &&
                        y < getHeight() * 0.30f
                ) {

                    openInfinityMeta();

                    return true;
                }
            }

            return true;
        }
    }
}
