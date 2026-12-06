package com.kursbul.api.client;

import com.kursbul.api.config.ImageProperties;
import java.net.URI;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * Cloudflare R2 through its S3 compatible API: the endpoint is R2_ENDPOINT, the region is "auto", the bucket is addressed
 * path-style and the keys are the ones in R2_ACCESS_KEY_ID / R2_SECRET_ACCESS_KEY (an API token limited to the one bucket).
 * The checksum settings are "when required" because R2 does not take the SDK's newer default trailing checksums.
 * The client is built once and makes no call until the first upload; nothing here ever logs a key or a secret.
 */
public class R2ImageStorage implements ImageStorage {

    /** Files never change (a new upload gets a new key), so browsers and the CDN may keep them for a year. */
    public static final String CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final S3Client client;
    private final String bucket;
    private final String publicBase;

    public R2ImageStorage(ImageProperties props) {
        this.bucket = props.bucket().trim();
        this.publicBase = stripTrailingSlash(props.publicBaseUrl().trim());
        this.client = S3Client.builder()
                .endpointOverride(URI.create(props.endpoint().trim()))
                .region(Region.of("auto"))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(props.accessKeyId().trim(), props.secretAccessKey().trim())))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType)
                    .cacheControl(CACHE_CONTROL).build(), RequestBody.fromBytes(bytes));
        } catch (SdkException e) {
            throw new ImageStorageException("Writing a file to the image storage failed (" + e.getClass().getSimpleName() + ").");
        }
    }

    @Override
    public void deleteByPrefix(String prefix) {
        try {
            String token = null;
            do {
                ListObjectsV2Response page = client.listObjectsV2(ListObjectsV2Request.builder().bucket(bucket).prefix(prefix)
                        .continuationToken(token).build());
                for (S3Object o : page.contents()) {
                    client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(o.key()).build());
                }
                token = Boolean.TRUE.equals(page.isTruncated()) ? page.nextContinuationToken() : null;
            } while (token != null);
        } catch (SdkException e) {
            throw new ImageStorageException("Deleting files from the image storage failed (" + e.getClass().getSimpleName() + ").");
        }
    }

    @Override
    public String publicUrl(String key) {
        return publicBase + "/" + key;
    }

    private static String stripTrailingSlash(String s) {
        String t = s;
        while (t.endsWith("/")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }
}
