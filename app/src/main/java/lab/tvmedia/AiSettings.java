package lab.tvmedia;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Stores the AMD Token Factory API key on-device. The key is entered by the
 * user at runtime and never hard-coded in the app.
 */
public final class AiSettings {
    public static final String BASE_URL = "https://developer.amd.com.cn/radeon/api/v1";
    public static final String MODEL = "DeepSeek-V4.1-Flash";

    private AiSettings() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("ai", Context.MODE_PRIVATE);
    }

    public static String apiKey(Context context) {
        return prefs(context).getString("api_key", "").trim();
    }

    public static boolean hasKey(Context context) {
        return !apiKey(context).isEmpty();
    }

    public static void saveApiKey(Context context, String key) {
        prefs(context).edit().putString("api_key", key == null ? "" : key.trim()).apply();
    }

    public static void clearApiKey(Context context) {
        prefs(context).edit().remove("api_key").apply();
    }
}
