package top.nkbe.npatch.util;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;

import org.matrix.vector.ipc.IRemotePreferenceCallback;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Canonical SQLite-backed storage and validation backend for NPatch remote preferences and files.
 *
 * <p>Preserves full object type fidelity (including {@code Set<String>} and arbitrary Serializables)
 * across IPC boundaries, mirroring the Vector daemon's schema while operating in rootless user mode.</p>
 */
public final class NPatchRemoteStore {
    public static final long CAP_REMOTE = 1L << 1;
    private static final String TAG = "NPatchRemoteStore";
    private static final String DB_NAME = "npatch-xposed-remote.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE = "configs";
    private static final String GROUP_SELECTION = "module_pkg_name = ? AND user_id = ? AND `group` = ?";
    private static final int PER_USER_RANGE = 100000;

    private static final Map<String, NPatchRemoteStore> INSTANCES = new ConcurrentHashMap<>();
    // All module stores in a process share one database file; separate helpers would open
    // independent connection pools against it and fail concurrent writes with SQLITE_BUSY.
    private static final Map<String, DatabaseHelper> HELPERS = new ConcurrentHashMap<>();

    private static final class CallbackState {
        final int userId;
        final IRemotePreferenceCallback callback;
        final IBinder.DeathRecipient deathRecipient;

        CallbackState(int userId, IRemotePreferenceCallback callback, IBinder.DeathRecipient deathRecipient) {
            this.userId = userId;
            this.callback = callback;
            this.deathRecipient = deathRecipient;
        }
    }

    private final Context context;
    private final String modulePackageName;
    private final DatabaseHelper dbHelper;
    private final Map<String, Set<CallbackState>> groupCallbacks = new ConcurrentHashMap<>();

    private NPatchRemoteStore(Context context, String modulePackageName) {
        Context appContext = context.getApplicationContext();
        this.context = appContext == null ? context : appContext;
        this.modulePackageName = requireModulePackage(modulePackageName);
        String dataDir = this.context.getApplicationInfo().dataDir;
        this.dbHelper = HELPERS.computeIfAbsent(
                dataDir == null ? "" : dataDir, ignored -> new DatabaseHelper(this.context));
    }

    public static NPatchRemoteStore get(Context context, String modulePackageName) {
        Objects.requireNonNull(context, "context");
        Context appContext = context.getApplicationContext();
        Context storageContext = appContext == null ? context : appContext;
        String safePackage = requireModulePackage(modulePackageName);
        String key = storageContext.getApplicationInfo().dataDir + ':' + safePackage;
        return INSTANCES.computeIfAbsent(
                key, ignored -> new NPatchRemoteStore(storageContext, safePackage));
    }

    private static int callingUserId() {
        return Binder.getCallingUid() / PER_USER_RANGE;
    }

    public Bundle requestPreferences(String group, IRemotePreferenceCallback callback) {
        int userId = callingUserId();
        String safeGroup = safeStorageName(group, "preference group");
        HashMap<String, Object> snapshot = new HashMap<>(getModulePrefs(userId, safeGroup));
        if (callback != null) {
            registerCallback(safeGroup, userId, callback);
        }
        Bundle result = new Bundle();
        result.putSerializable("map", snapshot);
        return result;
    }

    @SuppressWarnings("deprecation")
    public void updatePreferences(String group, Bundle diff) throws RemoteException {
        if (diff == null) {
            throw new RemoteException("Remote preference diff is null");
        }
        int userId = callingUserId();
        String safeGroup = safeStorageName(group, "preference group");

        boolean clear;
        Map<String, byte[]> values = new HashMap<>();
        try {
            clear = diff.getBoolean("clear", false);
            Serializable deletes = diff.getSerializable("delete");
            if (deletes instanceof Set<?>) {
                for (Object key : (Set<?>) deletes) {
                    if (key instanceof String) {
                        values.put((String) key, null);
                    }
                }
            }

            Serializable puts = diff.getSerializable("put");
            if (puts instanceof Map<?, ?>) {
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) puts).entrySet()) {
                    if (entry.getKey() instanceof String) {
                        Object value = entry.getValue();
                        values.put((String) entry.getKey(), value instanceof Serializable
                                ? serialize((Serializable) value) : null);
                    }
                }
            }
        } catch (IOException | RuntimeException exception) {
            throw preferenceFailure("Failed to encode remote preferences", exception);
        }

        applyPrefsDiff(userId, safeGroup, clear, values);
        notifyPreferenceChanges(safeGroup, userId, diff);
    }

    public void deletePreferences(String group) throws RemoteException {
        Bundle clearDiff = new Bundle();
        clearDiff.putBoolean("clear", true);
        updatePreferences(group, clearDiff);
    }

    public Map<String, Object> getModulePrefs(int userId, String group) {
        Map<String, Object> result = new LinkedHashMap<>();
        try (Cursor cursor = dbHelper.getReadableDatabase().query(
                TABLE, new String[]{"`key`", "data"},
                GROUP_SELECTION,
                new String[]{modulePackageName, Integer.toString(userId), group},
                null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                Object value = deserialize(cursor.getBlob(1));
                if (value != null) {
                    result.put(cursor.getString(0), value);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "getModulePrefs error for " + modulePackageName + "/" + group, t);
        }
        if (result.isEmpty() && userId != 0) {
            try (Cursor cursor = dbHelper.getReadableDatabase().query(
                    TABLE, new String[]{"`key`", "data"},
                    "module_pkg_name = ? AND user_id = 0 AND `group` = ?",
                    new String[]{modulePackageName, group},
                    null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    Object value = deserialize(cursor.getBlob(1));
                    if (value != null) {
                        result.put(cursor.getString(0), value);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "getModulePrefs fallback to user 0 error for " + modulePackageName + "/" + group, t);
            }
        }
        return result;
    }

    private void applyPrefsDiff(int userId, String group, boolean clear, Map<String, byte[]> diff) throws RemoteException {
        String user = Integer.toString(userId);
        try {
            SQLiteDatabase db = dbHelper.getWritableDatabase();
            db.beginTransaction();
            try {
                if (clear) {
                    db.delete(TABLE, GROUP_SELECTION, new String[]{modulePackageName, user, group});
                }
                for (Map.Entry<String, byte[]> entry : diff.entrySet()) {
                    String key = entry.getKey();
                    byte[] value = entry.getValue();
                    if (value == null) {
                        db.delete(TABLE, GROUP_SELECTION + " AND `key` = ?",
                                new String[]{modulePackageName, user, group, key});
                    } else {
                        ContentValues values = new ContentValues();
                        values.put("module_pkg_name", modulePackageName);
                        values.put("user_id", userId);
                        values.put("`group`", group);
                        values.put("`key`", key);
                        values.put("data", value);
                        if (db.replaceOrThrow(TABLE, null, values) == -1L) {
                            throw new RemoteException("Failed to replace remote preference");
                        }
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (RuntimeException exception) {
            throw preferenceFailure("Failed to persist remote preferences", exception);
        }
    }

    private static RemoteException preferenceFailure(String message, Exception cause) {
        RemoteException exception = new RemoteException(message);
        exception.initCause(cause);
        return exception;
    }

    public String[] listFiles() {
        String[] files = remoteFilesDir().list((dir, name) -> new File(dir, name).isFile());
        if (files == null) {
            return new String[0];
        }
        Arrays.sort(files);
        return files;
    }

    public ParcelFileDescriptor openFile(String name, boolean writable) throws RemoteException {
        File file = resolveRemoteFile(name);
        if (!writable && !file.isFile()) {
            return null;
        }
        if (writable) {
            File directory = remoteFilesDir();
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new RemoteException("Cannot create remote file directory");
            }
        }
        int mode = writable
                ? ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_READ_WRITE
                : ParcelFileDescriptor.MODE_READ_ONLY;
        try {
            return ParcelFileDescriptor.open(file, mode);
        } catch (Throwable throwable) {
            RemoteException error = new RemoteException("Cannot open remote file: " + name);
            error.initCause(throwable);
            throw error;
        }
    }

    public boolean deleteFile(String name) {
        try {
            return resolveRemoteFile(name).delete();
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private void registerCallback(String group, int userId, IRemotePreferenceCallback callback) {
        IBinder binder = callback.asBinder();
        Set<CallbackState> callbacks = groupCallbacks.computeIfAbsent(group, g -> ConcurrentHashMap.newKeySet());
        CallbackState[] stateHolder = new CallbackState[1];
        IBinder.DeathRecipient recipient = () -> {
            if (stateHolder[0] != null) {
                callbacks.remove(stateHolder[0]);
            }
        };
        CallbackState state = new CallbackState(userId, callback, recipient);
        stateHolder[0] = state;
        callbacks.add(state);
        try {
            binder.linkToDeath(recipient, 0);
        } catch (RemoteException exception) {
            callbacks.remove(state);
        }
    }

    private void notifyPreferenceChanges(String group, int userId, Bundle diff) {
        try {
            Uri notifyUri = Uri.parse("content://" + context.getPackageName() + ".remote/pref/" + modulePackageName + "/" + group);
            context.getContentResolver().notifyChange(notifyUri, null);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to notify preference change uri for " + modulePackageName, t);
        }

        Set<CallbackState> callbacks = groupCallbacks.get(group);
        if (callbacks == null || callbacks.isEmpty()) {
            return;
        }
        for (CallbackState state : callbacks) {
            if (state.userId != userId) continue;
            try {
                state.callback.onRemotePreferencesChanged(diff);
            } catch (RemoteException exception) {
                callbacks.remove(state);
            } catch (RuntimeException exception) {
                Log.w(TAG, "Remote preference callback failed", exception);
            }
        }
    }

    private File remoteFilesDir() {
        return new File(context.getFilesDir(), "npatch/remote/" + modulePackageName);
    }

    private File resolveRemoteFile(String name) {
        String safeName = requireFlatName(name, "remote file name");
        return new File(remoteFilesDir(), safeName);
    }

    private static String requireModulePackage(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) {
            throw new IllegalArgumentException("Invalid module package name");
        }
        return value;
    }

    private static String requireFlatName(String value, String label) {
        if (value == null || value.isEmpty() || value.equals(".") || value.equals("..")
                || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("Invalid " + label);
        }
        return value;
    }

    private static String safeStorageName(String value, String label) {
        String checked = requireFlatName(value, label);
        return checked.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private static byte[] serialize(Serializable value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        return bytes.toByteArray();
    }

    private static Object deserialize(byte[] blob) {
        if (blob == null) return null;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(blob))) {
            return in.readObject();
        } catch (Throwable t) {
            Log.w(TAG, "deserialize", t);
            return null;
        }
    }

    private static final class DatabaseHelper extends SQLiteOpenHelper {
        DatabaseHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                    + "module_pkg_name TEXT NOT NULL,"
                    + "user_id INTEGER NOT NULL,"
                    + "`group` TEXT NOT NULL,"
                    + "`key` TEXT NOT NULL,"
                    + "data BLOB,"
                    + "PRIMARY KEY (module_pkg_name, user_id, `group`, `key`))");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        }
    }
}
