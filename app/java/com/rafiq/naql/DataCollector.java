package com.rafiq.naql;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.Telephony;

import com.rafiq.naql.core.Item;
import com.rafiq.naql.core.MiniJson;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Reads the phone's own data into transfer items. Runs on a worker thread. */
public final class DataCollector {

    private static final Map<String, Uri> URI = new LinkedHashMap<String, Uri>();
    private static final Map<String, byte[]> BLOB = new LinkedHashMap<String, byte[]>();

    public interface Step {
        void onStep(String label);
    }

    public static String id(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(raw.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    public static String normalizeNumber(String n) {
        if (n == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        String digits = sb.toString();
        if (digits.length() > 9) return digits.substring(digits.length() - 9);
        return digits;
    }

    public static List<Item> collect(Context ctx, Set<String> cats, Step step) {
        URI.clear();
        BLOB.clear();
        List<Item> out = new ArrayList<Item>();
        if (cats.contains("contact")) {
            if (step != null) step.onStep("قراءة الأسماء");
            try { collectContacts(ctx, out); } catch (Exception ignored) {}
        }
        if (cats.contains("calllog")) {
            if (step != null) step.onStep("قراءة سجل المكالمات");
            try { collectCallLog(ctx, out); } catch (Exception ignored) {}
        }
        if (cats.contains("sms")) {
            if (step != null) step.onStep("قراءة الرسائل");
            try { collectSms(ctx, out); } catch (Exception ignored) {}
        }
        if (cats.contains("image")) {
            if (step != null) step.onStep("قراءة الصور");
            try { collectMedia(ctx, out, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Item.CAT_IMAGE, "Pictures/Naql", "img"); } catch (Exception ignored) {}
        }
        if (cats.contains("video")) {
            if (step != null) step.onStep("قراءة الفيديوهات");
            try { collectMedia(ctx, out, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Item.CAT_VIDEO, "Movies/Naql", "vid"); } catch (Exception ignored) {}
        }
        if (cats.contains("audio")) {
            if (step != null) step.onStep("قراءة الصوتيات");
            try { collectMedia(ctx, out, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Item.CAT_AUDIO, "Music/Naql", "aud"); } catch (Exception ignored) {}
        }
        return out;
    }

    public static InputStream open(Context ctx, Item it) throws Exception {
        byte[] b = BLOB.get(it.id);
        if (b != null) return new ByteArrayInputStream(b);
        Uri u = URI.get(it.id);
        if (u == null) throw new FileNotFoundException(it.name);
        InputStream in = ctx.getContentResolver().openInputStream(u);
        if (in == null) throw new FileNotFoundException(it.name);
        return in;
    }

    // ---------------------------------------------------------------- contacts

    private static final class ContactRec {
        long id;
        String name = "";
        List<String[]> phones = new ArrayList<String[]>();
        List<String> emails = new ArrayList<String>();
    }

    private static void collectContacts(Context ctx, List<Item> out) {
        Map<Long, ContactRec> byId = new LinkedHashMap<Long, ContactRec>();
        Cursor c = ctx.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE
                }, null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
        if (c != null) {
            while (c.moveToNext()) {
                long id = c.getLong(0);
                ContactRec r = byId.get(id);
                if (r == null) {
                    r = new ContactRec();
                    r.id = id;
                    byId.put(id, r);
                }
                if (r.name.isEmpty()) r.name = c.getString(1) == null ? "" : c.getString(1);
                String num = c.getString(2);
                if (num != null && !num.trim().isEmpty()) {
                    r.phones.add(new String[]{num, String.valueOf(c.getInt(3))});
                }
            }
            c.close();
        }
        Cursor e = ctx.getContentResolver().query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                new String[]{
                        ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Email.ADDRESS
                }, null, null, null);
        if (e != null) {
            while (e.moveToNext()) {
                ContactRec r = byId.get(e.getLong(0));
                if (r != null) {
                    String a = e.getString(1);
                    if (a != null && !a.trim().isEmpty()) r.emails.add(a);
                }
            }
            e.close();
        }

        for (ContactRec r : byId.values()) {
            if (r.phones.isEmpty() && r.emails.isEmpty()) continue;
            TreeSet<String> nums = new TreeSet<String>();
            for (String[] p : r.phones) nums.add(normalizeNumber(p[0]));
            nums.remove("");
            String key;
            if (!nums.isEmpty()) {
                StringBuilder kb = new StringBuilder();
                for (String n : nums) {
                    if (kb.length() > 0) kb.append('|');
                    kb.append(n);
                }
                key = "c:" + kb;
            } else {
                key = "c:e:" + r.name + ":" + r.emails.get(0);
            }
            Map<String, Object> rec = new LinkedHashMap<String, Object>();
            rec.put("name", r.name);
            List<Object> ph = new ArrayList<Object>();
            for (String[] p : r.phones) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("n", p[0]);
                m.put("t", Integer.parseInt(p[1]));
                ph.add(m);
            }
            rec.put("phones", ph);
            rec.put("emails", new ArrayList<Object>(r.emails));
            byte[] payload = MiniJson.write(rec).getBytes(com.rafiq.naql.core.Wire.UTF8);
            String id = id(key);
            BLOB.put(id, payload);
            out.add(new Item(id, Item.CAT_CONTACT, key, r.name.isEmpty() ? "بدون اسم" : r.name, null, payload.length, 0));
        }
    }

    // ---------------------------------------------------------------- call log

    private static void collectCallLog(Context ctx, List<Item> out) {
        Cursor c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION,
                        CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME},
                null, null, CallLog.Calls.DATE + " ASC");
        if (c == null) return;
        while (c.moveToNext()) {
            String num = c.getString(0) == null ? "" : c.getString(0);
            long date = c.getLong(1);
            long dur = c.getLong(2);
            int type = c.getInt(3);
            String name = c.getString(4) == null ? "" : c.getString(4);
            String key = "l:" + normalizeNumber(num) + "|" + date + "|" + type + "|" + dur;
            Map<String, Object> rec = new LinkedHashMap<String, Object>();
            rec.put("number", num);
            rec.put("date", date);
            rec.put("duration", dur);
            rec.put("type", type);
            rec.put("name", name);
            byte[] payload = MiniJson.write(rec).getBytes(com.rafiq.naql.core.Wire.UTF8);
            String id = id(key);
            BLOB.put(id, payload);
            out.add(new Item(id, Item.CAT_CALLLOG, key, num.isEmpty() ? "رقم مجهول" : num, null, payload.length, date));
        }
        c.close();
    }

    // ---------------------------------------------------------------- sms

    private static void collectSms(Context ctx, List<Item> out) {
        Cursor c = ctx.getContentResolver().query(Uri.parse("content://sms"),
                new String[]{"address", "date", "type", "body", "read", "status"},
                null, null, "date ASC");
        if (c == null) return;
        while (c.moveToNext()) {
            String addr = c.getString(0) == null ? "" : c.getString(0);
            long date = c.getLong(1);
            int type = c.getInt(2);
            String body = c.getString(3) == null ? "" : c.getString(3);
            int read = c.getInt(4);
            int status = c.getInt(5);
            String key = "s:" + normalizeNumber(addr) + "|" + date + "|" + type + "|" + body.length();
            Map<String, Object> rec = new LinkedHashMap<String, Object>();
            rec.put("address", addr);
            rec.put("date", date);
            rec.put("type", type);
            rec.put("body", body);
            rec.put("read", read);
            rec.put("status", status);
            byte[] payload = MiniJson.write(rec).getBytes(com.rafiq.naql.core.Wire.UTF8);
            String id = id(key);
            BLOB.put(id, payload);
            out.add(new Item(id, Item.CAT_SMS, key, addr.isEmpty() ? "رسالة" : addr, null, payload.length, date));
        }
        c.close();
    }

    // ---------------------------------------------------------------- media

    private static void collectMedia(Context ctx, List<Item> out, Uri collection, String cat, String dir, String prefix) {
        Cursor c = ctx.getContentResolver().query(collection,
                new String[]{
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.DATE_MODIFIED,
                        MediaStore.MediaColumns.MIME_TYPE
                }, null, null, MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
        if (c == null) return;
        while (c.moveToNext()) {
            long mediaId = c.getLong(0);
            String name = c.getString(1);
            long size = c.getLong(2);
            long mtime = c.getLong(3);
            if (name == null || size <= 0) continue;
            String key = "m:" + name.toLowerCase() + "|" + size;
            String id = id(key);
            Uri uri = ContentUris.withAppendedId(collection, mediaId);
            URI.put(id, uri);
            out.add(new Item(id, cat, key, name, dir, size, mtime * 1000L));
        }
        c.close();
    }

    // ---------------------------------------------------------------- picked folder (SAF)

    public static void collectTree(Context ctx, Uri tree, List<Item> out) {
        try {
            String rootId = DocumentsContract.getTreeDocumentId(tree);
            walk(ctx, tree, rootId, "", out, 0);
        } catch (Exception ignored) {}
    }

    private static void walk(Context ctx, Uri tree, String docId, String path, List<Item> out, int depth) {
        if (depth > 8) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(children, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
            }, null, null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0 : c.getLong(3);
                long mtime = c.isNull(4) ? 0 : c.getLong(4);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(ctx, tree, id, path + name + "/", out, depth + 1);
                } else if (size > 0) {
                    Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    String key = "d:" + name.toLowerCase() + "|" + size;
                    String iid = id(key);
                    URI.put(iid, doc);
                    out.add(new Item(iid, Item.CAT_DOC, key, name, "Download/Naql", size, mtime));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    public static Set<String> emptyCats() {
        return new LinkedHashSet<String>(Arrays.asList("contact", "calllog", "sms", "image", "video", "audio"));
    }

    private DataCollector() {}
}
