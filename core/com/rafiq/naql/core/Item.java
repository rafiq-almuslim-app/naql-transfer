package com.rafiq.naql.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** One unit of transfer: a media/file blob, or a single contact / call-log entry / SMS. */
public final class Item {

    public static final String CAT_CONTACT = "contact";
    public static final String CAT_CALLLOG = "calllog";
    public static final String CAT_SMS = "sms";
    public static final String CAT_IMAGE = "image";
    public static final String CAT_VIDEO = "video";
    public static final String CAT_AUDIO = "audio";
    public static final String CAT_DOC = "doc";

    public String id;      // stable id: hash of category + key
    public String cat;
    public String key;     // dedupe key, stable on both ends
    public String name;    // file name / label
    public String dir;     // destination sub-folder on the receiver, e.g. Pictures/Naql
    public long size;
    public long mtime;

    public Item() {}

    public Item(String id, String cat, String key, String name, String dir, long size, long mtime) {
        this.id = id;
        this.cat = cat;
        this.key = key;
        this.name = name;
        this.dir = dir;
        this.size = size;
        this.mtime = mtime;
    }

    public boolean isRecord() {
        return CAT_CONTACT.equals(cat) || CAT_CALLLOG.equals(cat) || CAT_SMS.equals(cat);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("cat", cat);
        m.put("key", key);
        m.put("name", name);
        if (dir != null) m.put("dir", dir);
        m.put("size", size);
        m.put("mtime", mtime);
        return m;
    }

    public static Item fromMap(Map<String, Object> m) {
        Item it = new Item();
        it.id = Wire.str(m, "id", "");
        it.cat = Wire.str(m, "cat", CAT_DOC);
        it.key = Wire.str(m, "key", "");
        it.name = Wire.str(m, "name", "file");
        it.dir = Wire.str(m, "dir", null);
        it.size = Wire.num(m, "size", 0);
        it.mtime = Wire.num(m, "mtime", 0);
        return it;
    }

    @Override
    public String toString() {
        return cat + ":" + name + " (" + size + ")";
    }
}
