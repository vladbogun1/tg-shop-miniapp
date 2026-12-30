package com.maxsolch.shop.recap.infra;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.recap.domain.RecapError;
import com.maxsolch.shop.recap.domain.RecapFiles;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * {@link RecapFiles} in a private bucket of its own: imgproxy and {@code /api/media} serve the product bucket only, and
 * the AI bucket deletes old files. The client is the one of the media module (its timeouts apply).
 */
@Slf4j
@Component
public class MinioRecapFiles implements RecapFiles {

    private static final String BUCKET = "year-recap";

    private final MinioClient client;

    public MinioRecapFiles(MinioClient client) {
        this.client = client;
    }

    @Override
    public boolean exists(int year, long adminId) {
        try {
            client.statObject(StatObjectArgs.builder().bucket(BUCKET).object(key(year, adminId)).build());
            return true;
        } catch (ErrorResponseException e) {
            if (!missing(e)) {
                log.warn("Year recap storage refused: {}", e.getMessage());
            }
            return false;
        } catch (Exception e) {
            log.warn("Year recap storage did not answer: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public Optional<String> read(int year, long adminId) {
        try (InputStream in = client.getObject(GetObjectArgs.builder().bucket(BUCKET).object(key(year, adminId)).build())) {
            return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (ErrorResponseException e) {
            if (missing(e)) {
                return Optional.empty();
            }
            log.warn("Year recap storage refused: {}", e.getMessage());
            throw new DomainException.Unavailable(RecapError.STORAGE_DOWN);
        } catch (Exception e) {
            log.warn("Could not read the year recap: {}", e.getMessage());
            throw new DomainException.Unavailable(RecapError.STORAGE_DOWN);
        }
    }

    @Override
    public void write(int year, long adminId, String html) {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(BUCKET).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(BUCKET).build());
            }
            client.putObject(PutObjectArgs.builder().bucket(BUCKET).object(key(year, adminId))
                    .stream(in, bytes.length, -1).contentType("text/html; charset=utf-8").build());
        } catch (Exception e) {
            log.warn("Could not store the year recap: {}", e.getMessage());
            throw new DomainException.Unavailable(RecapError.STORAGE_DOWN);
        }
    }

    /** No page for this admin, or no bucket before the first upload: the usual case, not worth a log line. */
    private static boolean missing(ErrorResponseException e) {
        String code = e.errorResponse().code();
        return "NoSuchKey".equals(code) || "NoSuchBucket".equals(code);
    }

    private static String key(int year, long adminId) {
        return year + "/" + adminId + ".html";
    }
}
