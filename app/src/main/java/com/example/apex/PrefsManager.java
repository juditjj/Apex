package com.example.apex;

import android.content.Context;
import android.content.SharedPreferences;

public class PrefsManager {
    private static final String PREF_NAME = "ApexPrefs";

    private static final String KEY_PUBLIC_CHAT_CLEARED_AT = "public_chat_cleared_at";

    private static final String KEY_USERNAME = "username";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_IS_LOGGED_IN = "is_logged_in";

    private final SharedPreferences prefs;
    private final SharedPreferences.Editor editor;

    public PrefsManager(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        editor = prefs.edit();
    }

    public void saveUser(String username, String email) {
        editor.putString(KEY_USERNAME, username);
        editor.putString(KEY_EMAIL, email);
        editor.putBoolean(KEY_IS_LOGGED_IN, true);
        editor.apply();
    }

    public boolean getIsLoggedIn() {
        return prefs.getBoolean(KEY_IS_LOGGED_IN, false);
    }

    public String getUsername() {
        return prefs.getString(KEY_USERNAME, null);
    }


    public void logout() {
        editor.clear();
        editor.apply();
    }

    public void clear() {
        logout();
    }

    public void savePrivateChatSession(String key, boolean isCreator) {
        editor.putString("current_private_channel_key", key);
        editor.putBoolean("current_private_channel_creator", isCreator);
        editor.apply();
    }

    public String getPrivateChatKey() {
        return prefs.getString("current_private_channel_key", null);
    }

    public boolean isPrivateChatCreator() {
        return prefs.getBoolean("current_private_channel_creator", false);
    }

    public void setPublicChatClearedAt(long time) {
        editor.putLong(KEY_PUBLIC_CHAT_CLEARED_AT, time).apply();
    }

    public long getPublicChatClearedAt() {
        return prefs.getLong(KEY_PUBLIC_CHAT_CLEARED_AT, 0);
    }

}