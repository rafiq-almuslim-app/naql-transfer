package com.rafiq.naql;

import android.content.Context;

import com.rafiq.naql.core.Item;
import com.rafiq.naql.core.Store;
import com.rafiq.naql.core.Wire;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** Android implementation of the receiver-side store. */
public final class AndroidStore implements Store {

    private final Context ctx;

    public AndroidStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    @Override
    public boolean exists(Item it) {
        return Importer.exists(ctx, it);
    }

    @Override
    public File part(Item it) throws IOException {
        File dir = new File(ctx.getFilesDir(), "parts");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("cannot create cache dir");
        return new File(dir, it.id + ".part");
    }

    @Override
    public void complete(Item it, File p) throws Exception {
        if (it.isRecord()) {
            byte[] data = readAll(p);
            Importer.importRecord(ctx, it, data);
        } else {
            Importer.saveFile(ctx, it, p);
        }
        //noinspection ResultOfMethodCallIgnored
        p.delete();
    }

    private static byte[] readAll(File f) throws IOException {
        long len = f.length();
        if (len > 4 * 1024 * 1024) throw new IOException("record too large");
        byte[] out = new byte[(int) len];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < out.length) {
                int n = in.read(out, off, out.length - off);
                if (n < 0) break;
                off += n;
            }
        } finally {
            in.close();
        }
        return out;
    }
}
