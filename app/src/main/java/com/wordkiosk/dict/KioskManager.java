package com.wordkiosk.dict;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.UserManager;
import android.provider.Settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class KioskManager {

    private static final String PREFS_NAME = "word_kiosk_prefs";
    private static final String KEY_PIN_HASH = "admin_pin_hash";
    private static final String KEY_KIOSK_ACTIVE = "kiosk_active";
    private static final String DEFAULT_PIN = "1234";

    private static final String[] USER_RESTRICTIONS = new String[]{
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA
    };

    private final Context context;
    private final DevicePolicyManager dpm;
    private final ComponentName adminComponent;
    private final SharedPreferences prefs;

    public KioskManager(Context context) {
        this.context = context.getApplicationContext();
        this.dpm = (DevicePolicyManager) this.context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        this.adminComponent = KioskDeviceAdminReceiver.getComponentName(this.context);
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isDeviceOwner() {
        return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
    }

    public boolean isInLockTaskMode() {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return false;
        return am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
    }

    public boolean isKioskEnabledPref() {
        return prefs.getBoolean(KEY_KIOSK_ACTIVE, true);
    }

    public void setKioskEnabledPref(boolean enabled) {
        prefs.edit().putBoolean(KEY_KIOSK_ACTIVE, enabled).apply();
    }

    public void enableKioskMode(Activity activity) {
        setKioskEnabledPref(true);
        if (!isDeviceOwner()) {
            return;
        }
        try {
            String pkg = context.getPackageName();
            String imePkg = getDefaultImePackage();
            if (imePkg != null && !imePkg.isEmpty() && !imePkg.equals(pkg)) {
                dpm.setLockTaskPackages(adminComponent, new String[]{pkg, imePkg});
            } else {
                dpm.setLockTaskPackages(adminComponent, new String[]{pkg});
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.setLockTaskFeatures(adminComponent, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS);
            }

            dpm.setStatusBarDisabled(adminComponent, true);
            try {
                dpm.setKeyguardDisabled(adminComponent, true);
            } catch (Exception ignored) {
            }

            for (String restriction : USER_RESTRICTIONS) {
                try {
                    dpm.addUserRestriction(adminComponent, restriction);
                } catch (Exception ignored) {
                }
            }

            // Set this app as the persistent default Home launcher
            IntentFilter homeFilter = new IntentFilter(Intent.ACTION_MAIN);
            homeFilter.addCategory(Intent.CATEGORY_HOME);
            homeFilter.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addPersistentPreferredActivity(
                    adminComponent,
                    homeFilter,
                    new ComponentName(pkg, MainActivity.class.getName())
            );

            if (!isInLockTaskMode()) {
                activity.startLockTask();
            }
        } catch (Exception ignored) {
        }
    }

    public void disableKioskMode(Activity activity) {
        setKioskEnabledPref(false);
        try {
            if (isInLockTaskMode()) {
                activity.stopLockTask();
            }
        } catch (Exception ignored) {
        }

        if (!isDeviceOwner()) {
            return;
        }

        try {
            dpm.setStatusBarDisabled(adminComponent, false);
            try {
                dpm.setKeyguardDisabled(adminComponent, false);
            } catch (Exception ignored) {
            }
            for (String restriction : USER_RESTRICTIONS) {
                try {
                    dpm.clearUserRestriction(adminComponent, restriction);
                } catch (Exception ignored) {
                }
            }
            dpm.clearPackagePersistentPreferredActivities(adminComponent, context.getPackageName());
            dpm.setLockTaskPackages(adminComponent, new String[]{});
        } catch (Exception ignored) {
        }
    }

    public boolean clearDeviceOwner(Activity activity) {
        disableKioskMode(activity);
        if (!isDeviceOwner()) {
            return false;
        }
        try {
            dpm.clearDeviceOwnerApp(context.getPackageName());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean verifyPin(String pin) {
        if (pin == null) return false;
        String storedHash = prefs.getString(KEY_PIN_HASH, null);
        if (storedHash == null) {
            return DEFAULT_PIN.equals(pin);
        }
        return storedHash.equals(sha256(pin));
    }

    public void setPin(String newPin) {
        prefs.edit().putString(KEY_PIN_HASH, sha256(newPin)).apply();
    }

    public String getAdbCommand() {
        return "adb shell dpm set-device-owner "
                + context.getPackageName() + "/.KioskDeviceAdminReceiver";
    }

    public String getDefaultImePackage() {
        try {
            String imeId = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (imeId != null && imeId.contains("/")) {
                return imeId.substring(0, imeId.indexOf('/'));
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return input;
        }
    }
}
