package com.rafiq.naql.core;

import java.io.File;

/**
 * Receiver-side storage. Implemented on Android by the media/contacts importer,
 * and by a plain directory store in the JVM test.
 */
public interface Store {

    /** True when this item is already on the receiving phone (dedupe). */
    boolean exists(Item it) throws Exception;

    /** The partial file for an interrupted transfer; may already hold bytes to resume from. */
    File part(Item it) throws java.io.IOException;

    /** Called once the last byte of the item has landed. */
    void complete(Item it, File part) throws Exception;

    /** Small items skip the disk round-trip: bytes are handed over directly. */
    default void completeBytes(Item it, byte[] data) throws Exception {
        File tmp = File.createTempFile("naql", ".part");
        java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
        out.write(data);
        out.close();
        complete(it, tmp);
    }
}
