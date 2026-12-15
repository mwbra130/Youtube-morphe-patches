package app.morphe.extension.music.patches;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class ClockAlarmBugLog {

    private static final String STAMP = "v7-ytm";
    private static final String STOCK_PACKAGE = "com.google.android.apps.youtube.music";
    private static final int MAX_LINES = 800;
    private static final int MAX_ITEMS = 20;

    private static Context context;
    private static Uri downloadsUri;
    private static String fileName;
    private static boolean enabled;
    private static boolean headerWritten;
    private static boolean handlerInstalled;
    private static boolean inHandler;
    private static boolean toastShown;
    private static int lineCount;
    private static int downloadsInsertAttempts;
    private static boolean downloadsErrorReported;
    private static boolean externalErrorReported;
    private static boolean publicErrorReported;
    private static boolean stockErrorReported;

    private ClockAlarmBugLog() {
    }

    public static void serviceOnCreate(Context ctx) {
        enabled = true;
        log(ctx, "service_oncreate_entry",
                "package=" + (ctx != null ? ctx.getPackageName() : "null"));
    }

    public static void getRootEntry(Context ctx, String caller, int uid, Bundle hints) {
        enabled = true;
        log(ctx, "getroot_entry", "caller=" + clean(caller) + " uid=" + uid
                + " hints=[" + bundleText(hints) + "]");
    }

    public static void getRootExit(Context ctx, Object root) {
        enabled = true;
        log(ctx, "getroot_exit", "root=" + rootText(root));
    }

    public static void loadChildrenEntry(Context ctx, String mediaId) {
        enabled = true;
        log(ctx, "onloadchildren_entry", "mediaId=" + clean(mediaId));
    }

    public static void request(String milestone, Object request) {
        enabled = true;
        log(null, milestone, requestText(request));
    }

    public static void sendResult(Object request, List<?> items) {
        enabled = true;
        StringBuilder values = new StringBuilder();
        values.append(requestText(request));
        if (items == null) {
            values.append(" send_count=null");
        } else {
            values.append(" send_count=").append(items.size());
            int shown = Math.min(items.size(), MAX_ITEMS);
            for (int i = 0; i < shown; i++) {
                values.append(" item").append(i).append("=[")
                        .append(itemText(items.get(i))).append("]");
            }
            if (items.size() > shown) {
                values.append(" items_truncated=").append(items.size() - shown);
            }
        }
        log(null, "send_result_entry", values.toString());
    }

    public static void premiumError(Object response) {
        enabled = true;
        log(null, "premium_error_response", protoText(response));
    }

    public static void event(String milestone) {
        if (!enabled) {
            return;
        }
        log(null, milestone, "");
    }

    public static void eventBool(String milestone, boolean value) {
        if (!enabled) {
            return;
        }
        log(null, milestone, "result=" + value);
    }

    private static synchronized void log(Context ctx, String milestone, String values) {
        try {
            if (lineCount >= MAX_LINES) {
                return;
            }
            if (!ensureContext(ctx)) {
                context = reflectApplication();
            }
            if (context == null) {
                return;
            }
            installHandler();
            if (!headerWritten) {
                headerWritten = true;
                writeLine("=== clock-ytm-bug session " + stamp()
                        + " app=ytm stamp=" + STAMP
                        + " pid=" + Process.myPid()
                        + " package=" + context.getPackageName()
                        + " version=" + version(context.getPackageName())
                        + " android=" + Build.VERSION.RELEASE
                        + " sdk=" + Build.VERSION.SDK_INT
                        + " device=" + clean(Build.MANUFACTURER + " " + Build.MODEL)
                        + " file=" + fileName()
                        + " thread=" + Thread.currentThread().getName());
                showToastOnce();
            }
            lineCount++;
            writeLine(stamp() + " app=ytm stamp=" + STAMP
                    + " milestone=" + milestone
                    + (values == null || values.isEmpty() ? "" : " " + values)
                    + " thread=" + Thread.currentThread().getName());
        } catch (Throwable error) {
            try {
                StringWriter trace = new StringWriter();
                error.printStackTrace(new PrintWriter(trace));
                writeLine(stamp() + " app=ytm stamp=" + STAMP
                        + " milestone=" + milestone + "_exception"
                        + " error=" + clean(String.valueOf(error))
                        + " stack=" + clean(trace.toString()));
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean ensureContext(Context ctx) {
        if (context == null && ctx != null) {
            Context app = null;
            try {
                app = ctx.getApplicationContext();
            } catch (Throwable ignored) {
            }
            context = app != null ? app : ctx;
        }
        return context != null;
    }

    private static Context reflectApplication() {
        try {
            Class<?> thread = Class.forName("android.app.ActivityThread");
            Method current = thread.getMethod("currentApplication");
            Object app = current.invoke(null);
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void showToastOnce() {
        if (toastShown || context == null) {
            return;
        }
        toastShown = true;
        final Context toastContext = context;
        final String message = "Bug file saved: " + fileName();
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Toast.makeText(toastContext, message, Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
        });
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static synchronized String fileName() {
        if (fileName == null) {
            String day = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
            fileName = "clock-ytm-bug-" + day + ".txt";
        }
        return fileName;
    }

    private static String version(String pkg) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            long code = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            return info.versionName + "(" + code + ")";
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static String clean(String value) {
        if (value == null) {
            return "null";
        }
        String cleaned = value.replace('\n', ' ').replace('\r', ' ').trim();
        if (cleaned.contains("@")) {
            return "redacted";
        }
        return cleaned.length() > 300 ? cleaned.substring(0, 300) + "..." : cleaned;
    }

    private static boolean sensitiveName(String name) {
        String lower = name.toLowerCase(Locale.US);
        return lower.contains("token") || lower.contains("account")
                || lower.contains("email") || lower.contains("auth")
                || lower.contains("password") || lower.contains("cookie");
    }

    private static List<Field> allFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class
                && !current.getName().startsWith("java.")
                && !current.getName().startsWith("android.")) {
            for (Field field : current.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    fields.add(field);
                }
            }
            current = current.getSuperclass();
        }
        return fields;
    }

    private static String bundleText(Bundle bundle) {
        if (bundle == null) {
            return "null";
        }
        StringBuilder text = new StringBuilder();
        try {
            for (String key : bundle.keySet()) {
                if (text.length() > 0) {
                    text.append(" ");
                }
                Object value = bundle.get(key);
                text.append(key).append("=");
                if (value instanceof Boolean || value instanceof Number) {
                    text.append(value);
                } else if (value == null) {
                    text.append("null");
                } else {
                    text.append(value.getClass().getSimpleName());
                }
            }
        } catch (Throwable error) {
            text.append("bundle_error=").append(clean(String.valueOf(error)));
        }
        return text.length() == 0 ? "empty" : text.toString();
    }

    private static String rootText(Object root) {
        if (root == null) {
            return "null";
        }
        StringBuilder text = new StringBuilder(root.getClass().getName());
        try {
            for (Field field : allFields(root.getClass())) {
                field.setAccessible(true);
                Object value = field.get(root);
                if (value instanceof String) {
                    text.append(" ").append(field.getName()).append("=")
                            .append(clean((String) value));
                } else if (value instanceof Bundle) {
                    text.append(" ").append(field.getName()).append("=[")
                            .append(bundleText((Bundle) value)).append("]");
                } else if (value instanceof Boolean || value instanceof Number) {
                    text.append(" ").append(field.getName()).append("=").append(value);
                }
            }
        } catch (Throwable error) {
            text.append(" reflect_error=").append(clean(String.valueOf(error)));
        }
        return text.toString();
    }

    private static String requestedId(Object request) {
        try {
            Method method = request.getClass().getMethod("patch_getRequestedMediaId");
            Object value = method.invoke(request);
            return clean(value != null ? String.valueOf(value) : null);
        } catch (Throwable ignored) {
            return "unavailable";
        }
    }

    private static String requestText(Object request) {
        if (request == null) {
            return "request=null";
        }
        StringBuilder text = new StringBuilder();
        text.append("request_class=").append(request.getClass().getName());
        text.append(" requested=").append(requestedId(request));
        try {
            for (Field field : allFields(request.getClass())) {
                if (sensitiveName(field.getName())) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(request);
                if (value == null) {
                    text.append(" ").append(field.getName()).append("=null");
                } else if (value instanceof String) {
                    text.append(" ").append(field.getName()).append("=")
                            .append(clean((String) value));
                } else if (value instanceof Boolean || value instanceof Number) {
                    text.append(" ").append(field.getName()).append("=").append(value);
                } else if (value instanceof Bundle) {
                    text.append(" ").append(field.getName()).append("=[")
                            .append(bundleText((Bundle) value)).append("]");
                } else if (value instanceof Enum) {
                    text.append(" ").append(field.getName()).append("=")
                            .append(((Enum<?>) value).name());
                } else {
                    text.append(" ").append(field.getName()).append("=[")
                            .append(nestedText(value)).append("]");
                }
            }
        } catch (Throwable error) {
            text.append(" reflect_error=").append(clean(String.valueOf(error)));
        }
        String result = text.toString();
        return result.length() > 2400 ? result.substring(0, 2400) + "..." : result;
    }

    private static String nestedText(Object value) {
        StringBuilder text = new StringBuilder(value.getClass().getName());
        try {
            for (Field field : allFields(value.getClass())) {
                if (sensitiveName(field.getName())) {
                    continue;
                }
                field.setAccessible(true);
                Object fieldValue = field.get(value);
                if (fieldValue instanceof String) {
                    text.append(" ").append(field.getName()).append("=")
                            .append(clean((String) fieldValue));
                } else if (fieldValue instanceof Boolean
                        || fieldValue instanceof Number) {
                    text.append(" ").append(field.getName()).append("=")
                            .append(fieldValue);
                } else if (fieldValue instanceof Enum) {
                    text.append(" ").append(field.getName()).append("=")
                            .append(((Enum<?>) fieldValue).name());
                }
            }
        } catch (Throwable ignored) {
        }
        return text.toString();
    }

    private static String itemText(Object item) {
        if (item == null) {
            return "null";
        }
        String id = "unknown";
        String flags = "unknown";
        try {
            Method getFlags = item.getClass().getMethod("getFlags");
            flags = String.valueOf(getFlags.invoke(item));
        } catch (Throwable ignored) {
        }
        try {
            Method getDescription = item.getClass().getMethod("getDescription");
            Object description = getDescription.invoke(item);
            if (description != null) {
                Method getMediaId = description.getClass().getMethod("getMediaId");
                Object mediaId = getMediaId.invoke(description);
                id = clean(mediaId != null ? String.valueOf(mediaId) : null);
            }
        } catch (Throwable ignored) {
        }
        if ("unknown".equals(id)) {
            id = nestedText(item);
        }
        return "id=" + id + " flags=" + flags;
    }

    private static String protoText(Object response) {
        if (response == null) {
            return "response=null";
        }
        StringBuilder text = new StringBuilder();
        text.append("response_class=").append(response.getClass().getName());
        try {
            for (Field field : allFields(response.getClass())) {
                if (sensitiveName(field.getName())) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(response);
                if (value instanceof Boolean || value instanceof Number) {
                    text.append(" ").append(field.getName()).append("=").append(value);
                } else if (value instanceof List) {
                    List<?> list = (List<?>) value;
                    text.append(" ").append(field.getName())
                            .append("_count=").append(list.size());
                    if (!list.isEmpty() && list.get(0) != null
                            && !(list.get(0) instanceof String)) {
                        text.append(" ").append(field.getName()).append("0=[")
                                .append(protoText(list.get(0))).append("]");
                    }
                }
            }
        } catch (Throwable error) {
            text.append(" reflect_error=").append(clean(String.valueOf(error)));
        }
        String result = text.toString();
        return result.length() > 1600 ? result.substring(0, 1600) + "..." : result;
    }

    private static synchronized void writeLine(String line) {
        if (context == null) {
            return;
        }
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        String downloadsError = null;
        String externalError = null;
        String publicError = null;
        String stockError = null;
        boolean downloadsOk = false;
        boolean externalOk = false;
        boolean publicOk = false;
        boolean stockOk = false;
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                downloadsOk = writeDownloads(bytes);
                if (!downloadsOk) {
                    downloadsError = "insert_or_open_returned_null";
                }
            } catch (Throwable error) {
                downloadsError = describeError(error);
            }
        } else {
            downloadsError = "sdk_below_29";
        }
        try {
            externalOk = writeExternalFiles(bytes);
            if (!externalOk) {
                externalError = "external_files_dir_unavailable";
            }
        } catch (Throwable error) {
            externalError = describeError(error);
        }
        try {
            publicOk = writePublicDownloads(bytes);
            if (!publicOk) {
                publicError = "public_downloads_unavailable";
            }
        } catch (Throwable error) {
            publicError = describeError(error);
        }
        try {
            stockOk = writeStockExternalFiles(bytes);
            if (!stockOk) {
                stockError = "stock_external_files_unavailable";
            }
        } catch (Throwable error) {
            stockError = describeError(error);
        }
        boolean anyOk = downloadsOk || externalOk || publicOk || stockOk;
        if (!downloadsOk && !downloadsErrorReported && anyOk) {
            downloadsErrorReported = true;
            writeSinkNote("downloads", downloadsError, externalOk, publicOk, stockOk);
        }
        if (!externalOk && !externalErrorReported && anyOk) {
            externalErrorReported = true;
            writeSinkNote("external_files", externalError, false, publicOk, stockOk);
            if (downloadsOk) {
                writeSinkNoteDownloadsOnly("external_files", externalError);
            }
        }
        if (!publicOk && !publicErrorReported && anyOk) {
            publicErrorReported = true;
            writeSinkNote("public_downloads", publicError, externalOk, false, stockOk);
            if (downloadsOk && !externalOk && !stockOk) {
                writeSinkNoteDownloadsOnly("public_downloads", publicError);
            }
        }
        if (!stockOk && !stockErrorReported && anyOk) {
            stockErrorReported = true;
            writeSinkNote("stock_external_files", stockError, externalOk, publicOk, false);
            if (downloadsOk && !externalOk && !publicOk) {
                writeSinkNoteDownloadsOnly("stock_external_files", stockError);
            }
        }
    }

    private static byte[] sinkNoteBytes(String sink, String error) {
        return (stamp() + " app=ytm stamp=" + STAMP
                + " milestone=sink_error sink=" + sink
                + " error=" + clean(error) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void writeSinkNote(String sink, String error, boolean toExternal,
                                      boolean toPublic, boolean toStock) {
        byte[] bytes = sinkNoteBytes(sink, error);
        if (toExternal) {
            try {
                writeExternalFiles(bytes);
            } catch (Throwable ignored) {
            }
        }
        if (toPublic) {
            try {
                writePublicDownloads(bytes);
            } catch (Throwable ignored) {
            }
        }
        if (toStock) {
            try {
                writeStockExternalFiles(bytes);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void writeSinkNoteDownloadsOnly(String sink, String error) {
        try {
            writeDownloads(sinkNoteBytes(sink, error));
        } catch (Throwable ignored) {
        }
    }

    private static String describeError(Throwable error) {
        return error.getClass().getSimpleName() + ": " + error.getMessage();
    }

    private static boolean writeDownloads(byte[] bytes) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        if (downloadsUri == null) {
            downloadsUri = findExistingDownloads(resolver);
        }
        if (downloadsUri == null) {
            if (downloadsInsertAttempts >= 3) {
                return false;
            }
            downloadsInsertAttempts++;
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, fileName());
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            downloadsUri = resolver.insert(
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    values);
            if (downloadsUri == null) {
                return false;
            }
        }
        OutputStream out = resolver.openOutputStream(downloadsUri, "wa");
        if (out == null) {
            downloadsUri = null;
            return false;
        }
        try {
            out.write(bytes);
            out.flush();
            if (out instanceof FileOutputStream) {
                ((FileOutputStream) out).getFD().sync();
            }
        } finally {
            out.close();
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Downloads.IS_PENDING, 0);
        resolver.update(downloadsUri, done, null, null);
        return true;
    }

    private static Uri findExistingDownloads(ContentResolver resolver) {
        Cursor cursor = null;
        try {
            cursor = resolver.query(
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=?",
                    new String[]{fileName()},
                    null);
            if (cursor != null && cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                return Uri.withAppendedPath(
                        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        String.valueOf(id));
            }
        } catch (Throwable ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
    }

    private static boolean writeExternalFiles(byte[] bytes) throws Exception {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            return false;
        }
        if (!dir.exists()) {
            dir.mkdirs();
        }
        writeFile(new File(dir, fileName()), bytes);
        return true;
    }

    private static boolean writeStockExternalFiles(byte[] bytes) throws Exception {
        File dir = new File(Environment.getExternalStorageDirectory(),
                "Android/data/" + STOCK_PACKAGE + "/files");
        if (!dir.exists() && !dir.mkdirs()) {
            return false;
        }
        writeFile(new File(dir, fileName()), bytes);
        return true;
    }

    private static boolean writePublicDownloads(byte[] bytes) throws Exception {
        File dir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) {
            return false;
        }
        writeFile(new File(dir, fileName()), bytes);
        return true;
    }

    private static void writeFile(File file, byte[] bytes) throws Exception {
        FileOutputStream out = new FileOutputStream(file, true);
        try {
            out.write(bytes);
            out.flush();
            out.getFD().sync();
        } finally {
            out.close();
        }
    }

    private static void installHandler() {
        if (handlerInstalled) {
            return;
        }
        handlerInstalled = true;
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            if (!inHandler) {
                inHandler = true;
                try {
                    StringWriter trace = new StringWriter();
                    error.printStackTrace(new PrintWriter(trace));
                    writeLine(stamp() + " app=ytm stamp=" + STAMP
                            + " milestone=uncaught_exception thread=" + thread.getName()
                            + " error=" + clean(String.valueOf(error))
                            + " stack=" + clean(trace.toString()));
                } catch (Throwable ignored) {
                }
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }
}
