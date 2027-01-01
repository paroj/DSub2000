package github.paroj.dsub2000.domain;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import github.paroj.dsub2000.util.Constants;

/** A single ping gets its own credentials, server version and authentication fallback state. */
public final class ServerTestContext extends ContextWrapper {
	ServerInfo serverInfo;
	private final DraftPreferences preferences = new DraftPreferences();

	public ServerTestContext(Context base) {
		super(base.getApplicationContext());
	}

	@Override
	public SharedPreferences getSharedPreferences(String name, int mode) {
		return Constants.PREFERENCES_FILE_NAME.equals(name) ? preferences : super.getSharedPreferences(name, mode);
	}

	// Only used by the ping worker. No writes, including token fallback flags, reach disk.
	private static final class DraftPreferences implements SharedPreferences, SharedPreferences.Editor {
		private final Map<String, Object> values = new HashMap<>();

		@Override public Map<String, ?> getAll() { return new HashMap<>(values); }
		@Override public boolean contains(String key) { return values.containsKey(key); }
		@Override public String getString(String key, String def) { return (String) values.getOrDefault(key, def); }
		@Override public boolean getBoolean(String key, boolean def) { return (boolean) values.getOrDefault(key, def); }
		@Override public int getInt(String key, int def) { return (int) values.getOrDefault(key, def); }
		@Override public float getFloat(String key, float def) { return (float) values.getOrDefault(key, def); }
		@Override public long getLong(String key, long def) { return (long) values.getOrDefault(key, def); }
		@SuppressWarnings("unchecked")
		@Override public Set<String> getStringSet(String key, Set<String> def) { return (Set<String>) values.getOrDefault(key, def); }

		@Override public Editor edit() { return this; }
		@Override public Editor putString(String key, String value) { values.put(key, value); return this; }
		@Override public Editor putStringSet(String key, Set<String> value) { values.put(key, value); return this; }
		@Override public Editor putBoolean(String key, boolean value) { values.put(key, value); return this; }
		@Override public Editor putInt(String key, int value) { values.put(key, value); return this; }
		@Override public Editor putLong(String key, long value) { values.put(key, value); return this; }
		@Override public Editor putFloat(String key, float value) { values.put(key, value); return this; }
		@Override public Editor remove(String key) { values.remove(key); return this; }
		@Override public Editor clear() { values.clear(); return this; }
		@Override public void apply() {}
		@Override public boolean commit() { return true; }
		@Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
		@Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
	}
}
