package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiFiles;
import com.maxsolch.shop.ai.app.AiFiles.Kept;
import com.maxsolch.shop.ai.app.AiPictures;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages.Picture;
import com.maxsolch.shop.procurement.infra.SupplyLookups;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The uploaded pictures on their way into a supply. The sizes are read from the storage: never call it inside a transaction. */
@Component
class SupplyFiles {

    static final int MOST = 40;
    /** As long as the supply itself: the originals are the grounds of its numbers. */
    private static final Duration KEEP = Duration.ofDays(3650);

    private final AiFiles files;
    private final AiPictures pictures;
    private final SupplyLookups lookups;
    private final Clock clock;

    SupplyFiles(AiFiles files, AiPictures pictures, SupplyLookups lookups, Clock clock) {
        this.files = files;
        this.pictures = pictures;
        this.lookups = lookups;
        this.clock = clock;
    }

    /** @param byPrint the files by what is on them: the same picture given twice is taken once */
    record Uploaded(Map<String, Kept> byPrint) {

        /** One for the same set of pictures in any order. */
        byte[] inputHash() {
            return SupplyJson.sha256(byPrint.keySet().stream().sorted().collect(Collectors.joining("\n")));
        }

        Uploaded without(Set<String> prints) {
            Map<String, Kept> left = new LinkedHashMap<>(byPrint);
            left.keySet().removeAll(prints);
            return new Uploaded(left);
        }
    }

    Uploaded look(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new DomainException.BadRequest(SupplyError.EMPTY_INPUT);
        }
        if (ids.size() > MOST) {
            throw new DomainException.BadRequest(SupplyError.TOO_MANY_FILES);
        }
        Map<String, Kept> once = new LinkedHashMap<>();
        for (Kept k : files.kept(ids)) {
            once.putIfAbsent(print(k.id(), k.sha256(), k.page()), k);
        }
        return new Uploaded(once);
    }

    SupplyPages pages(Uploaded given) {
        List<Long> own = given.byPrint.values().stream().map(Kept::id).toList();
        if (given.byPrint.values().stream().anyMatch(Kept::used) || lookups.pictureUsed(own)) {
            throw new DomainException.Conflict(SupplyError.FILE_USED);
        }
        Map<Long, AiPictures.Pixels> sizes = pictures.sizes(own);
        return SupplyPages.of(given.byPrint.entrySet().stream().map(e -> {
            AiPictures.Pixels p = sizes.get(e.getValue().id());
            return new Picture(e.getValue().id(), e.getValue().name(), e.getKey(), p.width(), p.height(), 0);
        }).toList());
    }

    void keep(SupplyPages pages) {
        files.keepUntil(ids(pages), clock.instant().plus(KEEP));
    }

    void release(SupplyPages pages) {
        files.release(ids(pages));
    }

    private static List<Long> ids(SupplyPages pages) {
        return pages.pages().stream().map(Picture::fileId).toList();
    }

    /** The pages of one PDF share its hash; a file of before the hashes is only itself. */
    private static String print(long id, String sha256, Integer page) {
        return sha256 == null ? "file:" + id : sha256 + (page == null ? "" : "#" + page);
    }
}
