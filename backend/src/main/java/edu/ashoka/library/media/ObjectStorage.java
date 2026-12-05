package edu.ashoka.library.media;

import java.io.IOException;

/** Storage abstraction for upload assets. LocalObjectStorage is used in development; an S3 implementation can be added for AWS (A5 §4). */
public interface ObjectStorage {
    void put(String key, byte[] data, String contentType) throws IOException;
    byte[] get(String key) throws IOException;
    void delete(String key) throws IOException;
}
