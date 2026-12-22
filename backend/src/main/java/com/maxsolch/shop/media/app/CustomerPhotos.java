package com.maxsolch.shop.media.app;

import com.maxsolch.shop.media.domain.Imgproxy;
import com.maxsolch.shop.media.domain.MediaError;
import com.maxsolch.shop.media.domain.ObjectStore;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.UploadedFile;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * A photo a customer shows to everybody (a review). Unlike a chat attachment it is public, so what is stored is never
 * the file they sent: imgproxy re-encodes it to a WebP of at most {@value #SIDE} px, turned upright and without
 * metadata — a phone photo carries the place it was taken at. The original lives only while imgproxy reads it.
 */
@Service
public class CustomerPhotos {

    static final int SIDE = 1600;
    /** imgproxy refuses more (IMGPROXY_MAX_SRC_RESOLUTION, megapixels): say so instead of a vague failure. */
    static final int MAX_MEGAPIXELS = 30;
    private static final String KINDS = "jpg, png, webp, heic";

    private final UploadValidator validator;
    private final ObjectStore store;
    private final Imgproxy imgproxy;

    public CustomerPhotos(UploadValidator validator, ObjectStore store, Imgproxy imgproxy) {
        this.validator = validator;
        this.store = store;
        this.imgproxy = imgproxy;
    }

    /** Checks, re-encodes and stores the photo; talks to the storage, so never call it inside a transaction. */
    public String storeForReview(UploadedFile file) {
        validator.validateImage(file);
        byte[] original = read(file);
        ImageHeader header = ImageHeader.of(original);
        if (header == null) {
            throw new DomainException.BadRequest(MediaError.BAD_FILE_TYPE, KINDS);
        }
        if ((long) header.width() * header.height() > MAX_MEGAPIXELS * 1_000_000L) {
            throw new DomainException.BadRequest(MediaError.IMAGE_TOO_LARGE, MAX_MEGAPIXELS);
        }
        UUID id = UUID.randomUUID();
        // imgproxy reads products/ only, hence the prefix of both keys.
        String source = "products/_import/" + id + "/source." + header.extension();
        store.put(source, new ByteArrayInputStream(original), original.length, header.contentType());
        try {
            byte[] photo = render(source);
            String key = "products/reviews/" + id + "/photo.webp";
            store.put(key, new ByteArrayInputStream(photo), photo.length, "image/webp");
            return key;
        } finally {
            store.removeQuietly(source);
        }
    }

    /** Best effort: losing a file in the storage must not fail the action of a person. */
    public void delete(String key) {
        store.removeQuietly(key);
    }

    private byte[] render(String source) {
        Imgproxy.Rendered rendered = imgproxy.fit(source, SIDE);
        if (rendered != null) {
            try (InputStream in = rendered.stream()) {
                byte[] photo = in.readAllBytes();
                if (photo.length > 0) {
                    return photo;
                }
            } catch (IOException e) {
                // reported below, like any other failed render
            }
        }
        throw new DomainException.BadRequest(MediaError.IMAGE_PROCESSING_FAILED);
    }

    private static byte[] read(UploadedFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new DomainException.BadRequest(MediaError.IMAGE_PROCESSING_FAILED);
        }
    }
}
