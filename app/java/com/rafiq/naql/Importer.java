package com.rafiq.naql;

import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Telephony;
import android.webkit.MimeTypeMap;

import com.rafiq.naql.core.Item;
import com.rafiq.naql.core.MiniJson;
import com.rafiq.naql.core.Wire;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Receiver-side dedupe indexes and the actual import into contacts, call log, messages and media. */
public final class Importer {

    private static Set<String> contacts;
    private static Set<String> calls;
    private static Set<String> sms;
    private static Set<String> media;
    private static Set<String> docs;

    public static int importedContacts;
    public static int importedCalls;
    public static int importedSms;
    public static int savedSmsFiles;
    public static int importedMedia;
    public static String smsNote = "";

    public static synchronized void reset() {
        contacts = null;
        calls = null;
        sms = null;
        media = null;
        docs = null;
        importedContacts = importedCalls = importedSms = savedSmsFiles = importedMedia = 0;
        smsNote = "";
    }

    // ------------------------------------------------------------ indexes

    private static synchronized Set<String> contactIndex(Context ctx) {
        if (contacts != null) return contacts;
        Set<String> s = new HashSet<String>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String n = DataCollector.normalizeNumber(c.getString(0));
                    if (!n.isEmpty()) s.add(n);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        contacts = s;
        return s;
    }

    private static synchronized Set<String> callIndex(Context ctx) {
        if (calls != null) return calls;
        Set<String> s = new HashSet<String>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE, CallLog.Calls.DURATION},
                    null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    s.add("l:" + DataCollector.normalizeNumber(c.getString(0)) + "|" + c.getLong(1) + "|" + c.getInt(2) + "|" + c.getLong(3));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        calls = s;
        return s;
    }

    private static synchronized Set<String> smsIndex(Context ctx) {
        if (sms != null) return sms;
        Set<String> s = new HashSet<String>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(Uri.parse("content://sms"),
                    new String[]{"address", "date", "type", "body"}, null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String body = c.getString(3) == null ? "" : c.getString(3);
                    s.add("s:" + DataCollector.normalizeNumber(c.getString(0)) + "|" + c.getLong(1) + "|" + c.getInt(2) + "|" + body.length());
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        sms = s;
        return s;
    }

    private static synchronized Set<String> mediaIndex(Context ctx) {
        if (media != null) return media;
        Set<String> s = new HashSet<String>();
        Uri[] cols = new Uri[]{
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        };
        for (Uri u : cols) {
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(u, new String[]{
                        MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE}, null, null, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        String n = c.getString(0);
                        long sz = c.getLong(1);
                        if (n != null) s.add("m:" + n.toLowerCase() + "|" + sz);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        }
        media = s;
        return s;
    }

    private static synchronized Set<String> docIndex(Context ctx) {
        if (docs != null) return docs;
        Set<String> s = new HashSet<String>();
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        new String[]{MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE},
                        MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?", new String[]{"Download/Naql%"}, null);
                if (c != null) {
                    while (c.moveToNext()) {
                        String n = c.getString(0);
                        if (n != null) s.add("d:" + n.toLowerCase() + "|" + c.getLong(1));
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Naql");
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) s.add("d:" + f.getName().toLowerCase() + "|" + f.length());
            }
        }
        docs = s;
        return s;
    }

    // ------------------------------------------------------------ dedupe

    public static boolean exists(Context ctx, Item it) {
        try {
            if (Item.CAT_CONTACT.equals(it.cat)) {
                Set<String> idx = contactIndex(ctx);
                String key = it.key.startsWith("c:") ? it.key.substring(2) : it.key;
                if (key.startsWith("e:")) return idx.contains("#e:" + key);
                for (String n : key.split("\\|")) {
                    if (!n.isEmpty() && idx.contains(n)) return true;
                }
                return false;
            }
            if (Item.CAT_CALLLOG.equals(it.cat)) return callIndex(ctx).contains(it.key);
            if (Item.CAT_SMS.equals(it.cat)) return smsIndex(ctx).contains(it.key);
            if (Item.CAT_DOC.equals(it.cat)) {
                return docIndex(ctx).contains(it.key);
            }
            return mediaIndex(ctx).contains(it.key);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ import

    public static void importRecord(Context ctx, Item it, byte[] payload) throws Exception {
        Map<String, Object> rec = MiniJson.parseObject(new String(payload, Wire.UTF8));
        if (Item.CAT_CONTACT.equals(it.cat)) {
            addContact(ctx, rec, it.key);
        } else if (Item.CAT_CALLLOG.equals(it.cat)) {
            addCall(ctx, rec);
        } else if (Item.CAT_SMS.equals(it.cat)) {
            addSms(ctx, rec);
        }
    }

    private static void addContact(Context ctx, Map<String, Object> rec, String key) throws Exception {
        String name = Wire.str(rec, "name", "");
        ArrayList<ContentProviderOperation> ops = new ArrayList<ContentProviderOperation>();
        ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build());
        if (!name.isEmpty()) {
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                    .build());
        }
        Object phonesObj = rec.get("phones");
        if (phonesObj instanceof List) {
            for (Object o : (List<?>) phonesObj) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                String num = String.valueOf(m.get("n"));
                int type = 2;
                Object t = m.get("t");
                if (t instanceof Number) type = ((Number) t).intValue();
                ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, num)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, type)
                        .build());
            }
        }
        Object emailsObj = rec.get("emails");
        if (emailsObj instanceof List) {
            for (Object o : (List<?>) emailsObj) {
                String addr = String.valueOf(o);
                ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, addr)
                        .withValue(ContactsContract.CommonDataKinds.Email.TYPE, 1)
                        .build());
            }
        }
        ctx.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
        importedContacts++;
        Set<String> idx = contactIndex(ctx);
        String k = key.startsWith("c:") ? key.substring(2) : key;
        if (k.startsWith("e:")) {
            idx.add("#e:" + k);
            return;
        }
        for (String n : k.split("\\|")) if (!n.isEmpty() && !n.startsWith("e:")) idx.add(n);
    }

    private static void addCall(Context ctx, Map<String, Object> rec) throws Exception {
        ContentValues cv = new ContentValues();
        cv.put(CallLog.Calls.NUMBER, Wire.str(rec, "number", ""));
        cv.put(CallLog.Calls.DATE, Wire.num(rec, "date", System.currentTimeMillis()));
        cv.put(CallLog.Calls.DURATION, Wire.num(rec, "duration", 0));
        cv.put(CallLog.Calls.TYPE, (int) Wire.num(rec, "type", 1));
        cv.put(CallLog.Calls.CACHED_NAME, Wire.str(rec, "name", ""));
        cv.put(CallLog.Calls.NEW, 0);
        ctx.getContentResolver().insert(CallLog.Calls.CONTENT_URI, cv);
        importedCalls++;
        callIndex(ctx).add("l:" + DataCollector.normalizeNumber(Wire.str(rec, "number", "")) + "|"
                + Wire.num(rec, "date", 0) + "|" + Wire.num(rec, "type", 1) + "|" + Wire.num(rec, "duration", 0));
    }

    private static void addSms(Context ctx, Map<String, Object> rec) throws Exception {
        ContentValues cv = new ContentValues();
        String addr = Wire.str(rec, "address", "");
        long date = Wire.num(rec, "date", System.currentTimeMillis());
        int type = (int) Wire.num(rec, "type", 1);
        String body = Wire.str(rec, "body", "");
        cv.put("address", addr);
        cv.put("date", date);
        cv.put("type", type);
        cv.put("body", body);
        cv.put("read", (int) Wire.num(rec, "read", 1));
        cv.put("status", (int) Wire.num(rec, "status", -1));
        cv.put("seen", 1);
        try {
            Uri target = type == 2 ? Telephony.Sms.Sent.CONTENT_URI : Telephony.Sms.Inbox.CONTENT_URI;
            ctx.getContentResolver().insert(target, cv);
            importedSms++;
            smsIndex(ctx).add("s:" + DataCollector.normalizeNumber(addr) + "|" + date + "|" + type + "|" + body.length());
        } catch (SecurityException se) {
            // not the default SMS app: keep the message in a file so nothing is lost
            File out = new File(ctx.getExternalFilesDir(null), "sms-backup-" + System.currentTimeMillis() + ".jsonl");
            FileOutputStream fos = new FileOutputStream(out, true);
            fos.write((MiniJson.write(rec) + "\n").getBytes(Wire.UTF8));
            fos.close();
            savedSmsFiles++;
            smsNote = "الرسائل اتحفظت في ملف: " + out.getAbsolutePath();
        }
    }

    // ------------------------------------------------------------ files

    public static File docTarget(Context ctx, Item it) {
        File base = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Naql");
        return new File(base, it.name);
    }

    public static void saveFile(Context ctx, Item it, File part) throws Exception {
        if (Item.CAT_DOC.equals(it.cat) && Build.VERSION.SDK_INT < 29) {
            File target = docTarget(ctx, it);
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            copy(part, new FileOutputStream(target));
            MediaScannerConnection.scanFile(ctx, new String[]{target.getAbsolutePath()}, null, null);
            importedMedia++;
            docIndex(ctx).add(it.key);
            return;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            Uri collection;
            if (Item.CAT_IMAGE.equals(it.cat)) collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            else if (Item.CAT_VIDEO.equals(it.cat)) collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            else if (Item.CAT_AUDIO.equals(it.cat)) collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            else collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);

            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, it.name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(it.name));
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, it.dir == null ? "Download/Naql" : it.dir);
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = cr.insert(collection, cv);
            if (uri == null) throw new Exception("insert failed");
            OutputStream os = cr.openOutputStream(uri);
            if (os == null) throw new Exception("no stream");
            copy(part, os);
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            importedMedia++;
            if (Item.CAT_DOC.equals(it.cat)) docIndex(ctx).add(it.key);
        } else {
            File dir = legacyDir(it.dir);
            if (dir != null) dir.mkdirs();
            File target = new File(dir, it.name);
            copy(part, new FileOutputStream(target));
            MediaScannerConnection.scanFile(ctx, new String[]{target.getAbsolutePath()}, null, null);
            importedMedia++;
        }
    }

    private static File legacyDir(String rel) {
        if (rel == null) rel = "Download/Naql";
        String[] parts = rel.split("/");
        String root = parts[0];
        String sub = parts.length > 1 ? parts[1] : "Naql";
        String dir;
        if ("Pictures".equals(root)) dir = Environment.DIRECTORY_PICTURES;
        else if ("Movies".equals(root)) dir = Environment.DIRECTORY_MOVIES;
        else if ("Music".equals(root)) dir = Environment.DIRECTORY_MUSIC;
        else dir = Environment.DIRECTORY_DOWNLOADS;
        return new File(Environment.getExternalStoragePublicDirectory(dir), sub);
    }

    private static String mimeOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase());
            if (m != null) return m;
        }
        return "application/octet-stream";
    }

    private static void copy(File from, OutputStream to) throws Exception {
        InputStream in = new FileInputStream(from);
        try {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) to.write(buf, 0, n);
            to.flush();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            try { to.close(); } catch (Exception ignored) {}
        }
    }

    public static boolean isDefaultSms(Context c) {
        try {
            String p = Telephony.Sms.getDefaultSmsPackage(c);
            return p != null && p.equals(c.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** Re-imports messages parked in files once the app is allowed to write the SMS database. */
    public static int importPendingSms(Context c) {
        File dir = c.getExternalFilesDir(null);
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return 0;
        int n = 0;
        for (File f : files) {
            if (!f.getName().startsWith("sms-backup-")) continue;
            boolean all = true;
            try {
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(new FileInputStream(f), Wire.UTF8));
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.trim().isEmpty()) continue;
                    try {
                        addSms(c, MiniJson.parseObject(line));
                        n++;
                    } catch (Exception e) {
                        all = false;
                    }
                }
                r.close();
            } catch (Exception e) {
                all = false;
            }
            if (all) f.delete();
        }
        return n;
    }

    public static String summary() {
        StringBuilder sb = new StringBuilder();
        if (importedContacts > 0) sb.append(importedContacts).append(" اسم\n");
        if (importedCalls > 0) sb.append(importedCalls).append(" مكالمة\n");
        if (importedSms > 0) sb.append(importedSms).append(" رسالة\n");
        if (savedSmsFiles > 0) sb.append(savedSmsFiles).append(" رسالة محفوظة في ملف\n");
        if (importedMedia > 0) sb.append(importedMedia).append(" ملف\n");
        return sb.toString();
    }

    private Importer() {}
}
