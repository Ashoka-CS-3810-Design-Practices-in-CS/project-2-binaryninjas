package edu.ashoka.library.media;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Placeholder for the production Amazon S3 adapter (A5 §4: S3 + presigned URLs, IAM role credentials).
 * Enable with app.storage.provider=s3 after adding the AWS SDK v2 "s3" dependency and implementing these three
 * methods with S3Client.putObject / getObject / deleteObject. Nothing else in the application needs to change.
 */
@Component
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "s3")
public class S3ObjectStorage implements ObjectStorage {
    @Override public void put(String key, byte[] data, String contentType) { throw new UnsupportedOperationException("S3 adapter not configured in this build"); }
    @Override public byte[] get(String key) { throw new UnsupportedOperationException("S3 adapter not configured in this build"); }
    @Override public void delete(String key) { throw new UnsupportedOperationException("S3 adapter not configured in this build"); }
}
