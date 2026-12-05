package dev.notune.transcribe;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class MarkerFileHelper {
    private static final String TAG = "MarkerFileHelper";
    public static final String TEMP_MARKER = ".tmp";
    public static final String MARKER_PAUSE_AUDIO = "pause_audio";
    public static final String MARKER_AUTO_STOP = "auto_stop";
    public static final String MARKER_STOP_ON_HIDE = "stop_on_hide";

    private static final Object IF_ABSENT_LOCK = new Object();

    private MarkerFileHelper() {
    }

    public static boolean exists(Context context, String fileName) {
        if (context == null || fileName == null) return false;
        return new File(context.getApplicationContext().getFilesDir(), fileName).exists();
    }

    public static void setExists(Context context, String fileName, boolean present) {
        if (context == null || fileName == null) return;
        File file = new File(context.getApplicationContext().getFilesDir(), fileName);
        if (present) {
            if (!file.exists()) {
                try {
                    file.createNewFile();
                } catch (IOException e) {
                    Log.e(TAG, "Failed to create marker file: " + fileName, e);
                }
            }
        } else {
            if (file.exists()) {
                file.delete();
            }
        }
    }

    public static String readString(Context context, String fileName, String defaultValue) {
        if (context == null || fileName == null) return defaultValue;
        File file = new File(context.getApplicationContext().getFilesDir(), fileName);
        if (!file.isFile()) return defaultValue;
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            Log.w(TAG, "Failed to read string marker: " + fileName, e);
            return defaultValue;
        }
    }

    public static boolean writeString(Context context, String fileName, String value) {
        if (context == null || fileName == null) return false;
        File dir = context.getApplicationContext().getFilesDir();
        return writeStringToFile(dir, fileName, value);
    }

    public static int readInt(Context context, String fileName, int defaultValue) {
        String s = readString(context, fileName, null);
        if (s == null || s.isEmpty()) return defaultValue;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public static boolean writeInt(Context context, String fileName, int value) {
        return writeString(context, fileName, Integer.toString(value));
    }

    public static void delete(Context context, String fileName) {
        if (context == null || fileName == null) return;
        File file = new File(context.getApplicationContext().getFilesDir(), fileName);
        if (file.exists()) {
            file.delete();
        }
    }

    public static String readStringFromFile(File dir, String fileName, String defaultValue) {
        if (dir == null || fileName == null) return defaultValue;
        File file = new File(dir, fileName);
        if (!file.isFile()) return defaultValue;
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return defaultValue;
        }
    }

     public static boolean writeStringToFile(File dir, String fileName, String value) {
         if (dir == null || fileName == null) return false;
         File file = new File(dir, fileName);
         if (value == null || value.isEmpty()) {
             if (file.exists()) {
                 return file.delete();
             }
             return true;
         }
         File temp = new File(dir, uniqueTempName(fileName));
         try (java.io.FileOutputStream os = new java.io.FileOutputStream(temp)) {
             os.write(value.getBytes(StandardCharsets.UTF_8));
             os.flush();
             os.getFD().sync();
             if (!promoteAtomic(temp, file)) {
                 Log.e(TAG, "Failed to atomically promote marker file: " + fileName);
                 return false;
             }
             return true;
         } catch (IOException e) {
             Log.e(TAG, "Failed to write temporary marker file: " + fileName, e);
             return false;
         } finally {
             if (temp.exists()) {
                 temp.delete();
             }
         }
     }

     private static boolean promoteAtomic(File temp, File destination) {
         if (temp == null || destination == null || !temp.exists()) {
             return false;
         }
         try {
             Files.move(temp.toPath(), destination.toPath(),
                     StandardCopyOption.ATOMIC_MOVE,
                     StandardCopyOption.REPLACE_EXISTING);
             return true;
         } catch (AtomicMoveNotSupportedException e) {
             try {
                 Files.move(temp.toPath(), destination.toPath(),
                         StandardCopyOption.REPLACE_EXISTING);
                 return true;
             } catch (IOException ex) {
                 return false;
             }
         } catch (IOException e) {
             return false;
         }
     }

    private static String uniqueTempName(String fileName) {
        return fileName + TEMP_MARKER + Thread.currentThread().getId() + "-" + System.nanoTime();
    }

     public static int readIntFromFile(File dir, String fileName, int defaultValue) {
         String s = readStringFromFile(dir, fileName, null);
         if (s == null || s.isEmpty()) return defaultValue;
         try {
             return Integer.parseInt(s);
         } catch (NumberFormatException e) {
             return defaultValue;
         }
     }

     public static boolean writeIntToFile(File dir, String fileName, int value) {
         return writeStringToFile(dir, fileName, Integer.toString(value));
     }

    public static boolean writeStringIfAbsentToFile(File dir, String fileName, String value) {
        if (dir == null || fileName == null) return false;
        synchronized (IF_ABSENT_LOCK) {
            File file = new File(dir, fileName);
            if (file.exists()) return false;
            if (value == null || value.isEmpty()) return false;
            File temp = new File(dir, uniqueTempName(fileName));
            try (java.io.FileOutputStream os = new java.io.FileOutputStream(temp)) {
                os.write(value.getBytes(StandardCharsets.UTF_8));
                os.flush();
                os.getFD().sync();
                try {
                    Files.move(temp.toPath(), file.toPath(),
                            StandardCopyOption.ATOMIC_MOVE);
                    return true;
                } catch (java.nio.file.FileAlreadyExistsException e) {
                    return false;
                } catch (IOException e) {
                    Log.e(TAG, "Failed to promote marker file: " + fileName, e);
                    return false;
                }
            } catch (IOException e) {
                Log.e(TAG, "Failed to write temporary marker file: " + fileName, e);
                return false;
            } finally {
                if (temp.exists()) {
                    temp.delete();
                }
            }
        }
    }

    public static boolean writeStringIfAbsent(Context context, String fileName, String value) {
        if (context == null || fileName == null) return false;
        File dir = context.getApplicationContext().getFilesDir();
        return writeStringIfAbsentToFile(dir, fileName, value);
    }
}
