package edu.hitsz.platform;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.util.UUID;

/**
 * @brief 本机在好友系统里的唯一标识。
 * <p>
 * 用系统的 {@code ANDROID_ID} 而不是随机 UUID：它对「同一个应用 + 同一个用户 +
 * 同一台设备」稳定，卸载重装也不变，所以重新装回应用后，同学那边认得的还是你。
 * <p>
 * 取不到时（极少数定制 ROM）回落到偏好里存一个随机值——这个值卸载就没了，
 * 但至少不会让好友功能直接不可用。
 */
public final class DeviceIdentity {

    /** @brief 随机落回值在偏好里的键。 */
    private static final String KEY_DEVICE_ID = "friend_device_id";

    /** @brief 某些早期设备/模拟器会返回这个已知无效值。 */
    private static final String INVALID_ANDROID_ID = "9774d56d682e549c";

    private DeviceIdentity() {
    }

    /**
     * @brief 取本机设备标识。
     *
     * @param context 任意 Context
     * @return 非空标识
     */
    public static String id(Context context) {
        String androidId = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId != null && !androidId.isEmpty()
                && !INVALID_ANDROID_ID.equalsIgnoreCase(androidId)) {
            return androidId;
        }
        SharedPreferences prefs = context.getSharedPreferences(
                PlayerNameStore.PREFS_NAME, Context.MODE_PRIVATE);
        String stored = prefs.getString(KEY_DEVICE_ID, null);
        if (stored != null && !stored.isEmpty()) {
            return stored;
        }
        String generated = UUID.randomUUID().toString().replace("-", "");
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply();
        return generated;
    }
}
