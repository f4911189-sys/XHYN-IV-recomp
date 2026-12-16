package com.xhyn.stock;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Adapter supporting both pinned obfuscated v442 DEX and unobfuscated Test 2 DEX. */
final class StockApi {
    static final String LAUNCHER = "com.libertyrecomp.LauncherActivity";
    static final String GAME = "com.libertyrecomp.LibertyActivity";

    static File data(Context c) {
        File f = c.getExternalFilesDir(null);
        return f == null ? c.getFilesDir() : f;
    }

    static File layer(Context c) {
        return new File(data(c), "xhyn-layer");
    }

    static boolean hasObfuscatedStock() {
        try {
            Class.forName("a.i");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    static Object call(String owner, String method, Class<?>[] types, Object... args) throws IOException {
        try {
            Method m = Class.forName(owner).getDeclaredMethod(method, types);
            m.setAccessible(true);
            return m.invoke(null, args);
        } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
            throw new IOException("Stock interface " + method + ": " + FilesEx.error(e), e);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, String> settings(Context c) throws IOException {
        if (hasObfuscatedStock()) {
            return new LinkedHashMap<>((Map<String, String>) call("a.i", "E", new Class[]{Context.class, File.class}, c, data(c)));
        }
        Map<String, String> out = StockDefaults.read(c);
        try {
            File cfg = (File) call("com.libertyrecomp.MobileConfig", "file", new Class[]{File.class}, data(c));
            out.putAll((Map<String, String>) call("com.libertyrecomp.MobileConfig", "read", new Class[]{File.class}, cfg));
        } catch (IOException ignored) {
        }
        return out;
    }

    static void saveSettings(Context c, Map<String, String> changes) throws IOException {
        for (Map.Entry<String, String> entry : changes.entrySet()) {
            SettingSchema.Entry definition = SettingSchema.find(entry.getKey());
            if (definition == null || !definition.accepts(entry.getValue())) {
                throw new IOException("Unsupported setting: " + entry.getKey());
            }
        }
        if (hasObfuscatedStock()) {
            call("a.i", "J", new Class[]{File.class, Map.class}, data(c), changes);
            return;
        }
        File cfg = (File) call("com.libertyrecomp.MobileConfig", "file", new Class[]{File.class}, data(c));
        call("com.libertyrecomp.MobileConfig", "update", new Class[]{File.class, Map.class}, cfg, changes);
    }

    static File game(Context c) throws IOException {
        if (hasObfuscatedStock()) {
            return ((File) call("a.i", "q", new Class[]{Context.class, File.class}, c, data(c))).getCanonicalFile();
        }
        try {
            File root = (File) call("com.libertyrecomp.GameStorage", "installRoot", new Class[]{File.class}, data(c));
            return new File(root, "game").getCanonicalFile();
        } catch (IOException e) {
            return new File(data(c), "LibertyRecomp/game").getCanonicalFile();
        }
    }

    static ArrayList<String> arguments(Context c) throws IOException {
        File file = new File(data(c), "args.txt");
        if (file.exists()) {
            FilesEx.regular(file);
            if (file.length() > 262144) {
                throw new IOException("The launch arguments file exceeds 256 KiB.");
            }
        }
        if (hasObfuscatedStock()) {
            return new ArrayList<>(Arrays.asList((String[]) call(GAME, "d", new Class[]{File.class}, file)));
        }
        ArrayList<String> result = new ArrayList<>();
        if (file.isFile()) {
            for (String raw : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (!line.isEmpty() && !line.startsWith("#")) {
                    result.add(line);
                }
            }
        }
        return result;
    }

    static File saves(Context c) throws IOException {
        ArrayList<String> args = arguments(c);
        File game = game(c);
        File root;
        if (hasObfuscatedStock()) {
            root = ((File) call("a.i", "m", new Class[]{File.class, ArrayList.class}, game, args)).getCanonicalFile();
        } else {
            File custom = null;
            for (String line : args) {
                if (line.startsWith("--saved_game_root=")) {
                    custom = new File(line.substring(18));
                }
            }
            root = (custom != null ? custom : new File(game.getParentFile(), "save")).getCanonicalFile();
        }
        for (File protectedFolder : new File[]{game, data(c).getCanonicalFile(), c.getFilesDir().getCanonicalFile()}) {
            if (protectedFolder.toPath().startsWith(root.toPath())) {
                throw new IOException("The save path contains game or app data. Select a dedicated save folder before using backup tools.");
            }
        }
        if (root.exists() && !root.isDirectory()) {
            throw new IOException("The configured save destination is not a folder.");
        }
        return root;
    }

    static void launch(Activity a) throws IOException {
        if (!a.getClass().getName().equals(LAUNCHER)) {
            throw new IOException("Open Play from the home screen.");
        }
        if (SaveRecovery.pending(a)) {
            throw new IOException("An interrupted save restore needs recovery. Open Saves before playing.");
        }
        if (new File(DataMods.store(a), "transaction").exists()) {
            throw new IOException("A data-mod transaction needs recovery. Open Data mods before playing.");
        }
        NextSettings.prepareLaunch(a);
        try {
            a.getClass().getMethod("o").invoke(a);
            return;
        } catch (NoSuchMethodException ignored) {
        } catch (ReflectiveOperationException e) {
            throw new IOException(FilesEx.error(e), e);
        }
        try {
            Method play = a.getClass().getDeclaredMethod("play", boolean.class);
            play.setAccessible(true);
            play.invoke(a, false);
        } catch (NoSuchMethodException missingPlay) {
            try {
                a.startActivity(new Intent(a, Class.forName(GAME)));
            } catch (ClassNotFoundException e) {
                throw new IOException(FilesEx.error(e), e);
            }
        } catch (ReflectiveOperationException e) {
            throw new IOException(FilesEx.error(e), e);
        }
    }

    static boolean playing(Context c) {
        ActivityManager manager = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo p : processes) {
                if ((c.getPackageName() + ":game").equals(p.processName)) {
                    return true;
                }
            }
        }
        return false;
    }

    static void offline(Context c) throws IOException {
        if (playing(c)) {
            throw new IOException("Exit the game before changing these files.");
        }
    }

    static void openTouch(Context c) throws IOException {
        boolean loaded = false;
        try {
            loaded = Boolean.TRUE.equals(call("com.libertyrecomp.Installer", "c", new Class[]{Context.class}, c));
        } catch (IOException ignored) {
            try {
                loaded = Boolean.TRUE.equals(call("com.libertyrecomp.Installer", "load", new Class[]{Context.class}, c));
            } catch (IOException ignoredAgain) {
                try {
                    System.loadLibrary("liberty_install");
                    loaded = true;
                } catch (UnsatisfiedLinkError e) {
                    throw new IOException("The touch editor native library could not be loaded: " + e.getMessage(), e);
                }
            }
        }
        if (!loaded) {
            throw new IOException("The stock touch editor could not be loaded.");
        }
        touch("nativeOpen", new Class[]{String.class}, new File(data(c), "LibertyRecomp/touch-controls.ini").getAbsolutePath());
    }

    static Object touch(String name, Class<?>[] types, Object... args) throws IOException {
        return call("com.libertyrecomp.TouchLayoutSettings", name, types, args);
    }

    static String touchGet(String key) throws IOException {
        return (String) touch("nativeGet", new Class[]{String.class}, key);
    }

    static void touchSet(String key, String value) throws IOException {
        if (!Boolean.TRUE.equals(touch("nativeSet", new Class[]{String.class, String.class}, key, value))) {
            throw new IOException("The stock editor rejected " + key + ".");
        }
    }

    private StockApi() {}
}
