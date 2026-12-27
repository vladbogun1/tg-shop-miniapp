package com.maxsolch.shop.ai.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.domain.AiFileObjects;
import com.maxsolch.shop.ai.domain.ChatModel.ImagePart;
import com.maxsolch.shop.ai.domain.PicturePart;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Parts of the stored pictures: the original is read once and never changed, each part is turned, cut out and only then
 * brought to the size the model takes. Several tasks may look at the same picture, so nothing here depends on which
 * task the file was attached to. All the parts or none: an invoice without a page would be read as complete.
 */
@Service
public class AiPictures {

    public record Pixels(int width, int height) {
    }

    private final AiFileRepository files;
    private final AiFileObjects objects;
    private final AiImagePrep prep;
    private final ObjectMapper mapper;

    public AiPictures(AiFileRepository files, AiFileObjects objects, AiImagePrep prep, ObjectMapper mapper) {
        this.files = files;
        this.objects = objects;
        this.prep = prep;
        this.mapper = mapper;
    }

    /** For the model: it shrinks anything bigger itself, and worse. */
    public List<ImagePart> cut(List<PicturePart> parts) {
        return cut(parts, AiImagePrep.MAX_SIDE);
    }

    /** @param maxSide a longer side is shrunk to it; the text recognizer reads small print better at full size */
    public List<ImagePart> cut(List<PicturePart> parts, int maxSide) {
        Map<Long, AiFile> rows = rows(parts.stream().map(PicturePart::fileId).toList());
        List<ImagePart> out = new ArrayList<>();
        for (PicturePart p : parts) {
            byte[] bytes = bytes(rows.get(p.fileId()));
            out.add(p.turns() == 0 && PicturePart.Area.ALL.equals(p.area()) && small(bytes, maxSide)
                    ? new ImagePart(rows.get(p.fileId()).getMime(), bytes) : prep.onWorker(() -> cut(bytes, p, maxSide)));
        }
        return out;
    }

    /** Width and height as stored, before any turn. */
    public Map<Long, Pixels> sizes(Collection<Long> fileIds) {
        Map<Long, Pixels> out = new HashMap<>();
        rows(fileIds).forEach((id, f) -> out.put(id, size(bytes(f))));
        return out;
    }

    String json(List<PicturePart> parts) {
        try {
            return mapper.writeValueAsString(parts);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    List<PicturePart> parts(String json) {
        try {
            return mapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("image manifest of a task", e);
        }
    }

    private static ImagePart cut(byte[] bytes, PicturePart p, int maxSide) throws java.io.IOException {
        BufferedImage img = AiImagePrep.turn(AiImagePrep.decode(bytes), p.turns());
        PicturePart.Area a = p.area();
        int left = at(a.left(), img.getWidth());
        int top = at(a.top(), img.getHeight());
        int w = Math.max(1, at(a.right(), img.getWidth()) - left);
        int h = Math.max(1, at(a.bottom(), img.getHeight()) - top);
        BufferedImage strip = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = strip.createGraphics();
        g.setPaint(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.drawImage(img, -left, -top, null);
        g.dispose();
        double k = Math.min(1.0, (double) maxSide / Math.max(w, h));
        return new ImagePart("image/png", AiImagePrep.encode(k < 1 ? AiImagePrep.scale(strip, k) : strip, false));
    }

    private static int at(int share, int whole) {
        return (int) Math.round((double) share * whole / PicturePart.Area.WHOLE);
    }

    private boolean small(byte[] bytes, int maxSide) {
        Pixels s = size(bytes);
        return Math.max(s.width(), s.height()) <= maxSide;
    }

    private static Pixels size(byte[] bytes) {
        return AiImagePrep.size(bytes);
    }

    private Map<Long, AiFile> rows(Collection<Long> ids) {
        Map<Long, AiFile> rows = new HashMap<>();
        files.findByIdIn(ids).forEach(f -> rows.put(f.getId(), f));
        if (!rows.keySet().containsAll(ids)) {
            throw new DomainException.Conflict(AiError.FILES_GONE);
        }
        return rows;
    }

    private byte[] bytes(AiFile f) {
        byte[] bytes = objects.get(f.getObjectKey());
        if (bytes == null) {
            throw new DomainException.Conflict(AiError.FILES_GONE);
        }
        return bytes;
    }
}
