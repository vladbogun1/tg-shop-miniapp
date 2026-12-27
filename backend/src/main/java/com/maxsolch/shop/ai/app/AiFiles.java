package com.maxsolch.shop.ai.app;

import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.domain.AiFileObjects;
import com.maxsolch.shop.ai.domain.AiJob;
import com.maxsolch.shop.ai.domain.ChatModel.ImagePart;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongFunction;

/**
 * The pictures of documents for the supply reader: upload (checked and re-encoded by {@link AiImagePrep}, stored in the
 * bucket of their own), delete, hand to a task, read by the task, and the nightly removal of what is past its time.
 * One task reads at most {@value #MAX_IMAGES} pictures (a PDF page is one picture): the cost and the answer length grow
 * with every one, and an invoice of more pages is read in two goes. Files are the admin's own: nobody else lists,
 * previews, deletes or attaches them.
 */
@Service
public class AiFiles {

    public static final int MAX_IMAGES = 10;
    /** Uploaded and not used yet: a supply may be a dozen screenshots, read in several goes. */
    static final int MAX_WAITING = 40;
    private static final int CLEAN_BATCH = 200;

    /** What the screen gets about a stored picture. */
    public record FileDto(long id, String uploadId, String name, String mime, int size, Integer page, Instant expiresAt) {

        static FileDto of(AiFile f) {
            return new FileDto(f.getId(), f.getUploadId(), f.getName(), f.getMime(), f.getSize(), f.getPage(),
                    f.getExpiresAt());
        }
    }

    /** A picture to show in the screen. */
    public record Content(byte[] bytes, String mime) {
    }

    private final AiFileRepository files;
    private final AiFileObjects objects;
    private final AiImagePrep prep;
    private final CurrentActor actor;
    private final Clock clock;

    public AiFiles(AiFileRepository files, AiFileObjects objects, AiImagePrep prep, CurrentActor actor, Clock clock) {
        this.files = files;
        this.objects = objects;
        this.prep = prep;
        this.actor = actor;
        this.clock = clock;
    }

    /** Stores one uploaded file; a PDF gives one picture per page. All or nothing: a failure removes what was stored. */
    public List<FileDto> upload(String name, byte[] content) {
        long adminId = actor.userId();
        List<AiImagePrep.Image> images = prep.prepare(content);
        int waiting = unused(adminId).size();
        if (waiting + images.size() > MAX_WAITING) {
            throw new DomainException.BadRequest(AiError.FILES_OVER, MAX_WAITING, waiting, images.size());
        }
        String uploadId = UUID.randomUUID().toString();
        String sha = sha256(content);
        String label = clean(name);
        List<AiFile> saved = new ArrayList<>();
        try {
            for (AiImagePrep.Image img : images) {
                String key = "u" + adminId + "/" + uploadId + "-" + (img.page() == null ? 1 : img.page())
                        + ("image/jpeg".equals(img.mime()) ? ".jpg" : ".png");
                objects.put(key, img.bytes(), img.mime());
                String shown = img.page() == null ? label : label + " (стр. " + img.page() + ")";
                saved.add(files.save(AiFile.of(adminId, uploadId, shown, key, img.mime(), img.bytes().length,
                        img.page(), sha, clock.instant())));
            }
        } catch (RuntimeException e) {
            saved.forEach(f -> objects.removeQuietly(f.getObjectKey()));
            files.deleteAll(saved);
            throw e;
        }
        return saved.stream().map(FileDto::of).toList();
    }

    /**
     * Other stored pictures with the same content as these (the same file uploaded again): what a supply checks to say
     * «this invoice is already in draft №N». Only files still kept (90 days) and stored since V95 take part.
     */
    @Transactional(readOnly = true)
    public Set<Long> sameContentAs(Collection<Long> ids) {
        Set<Long> given = new HashSet<>(ids == null ? List.of() : ids);
        if (given.isEmpty()) {
            return Set.of();
        }
        Set<String> hashes = new HashSet<>();
        files.findByIdIn(given).forEach(f -> {
            if (f.getContentSha256() != null) {
                hashes.add(f.getContentSha256());
            }
        });
        Set<Long> out = new HashSet<>();
        if (!hashes.isEmpty()) {
            files.findByContentSha256In(hashes).forEach(f -> out.add(f.getId()));
        }
        out.removeAll(given);
        return out;
    }

    /** @param used a task or a supply has it already */
    public record Kept(long id, String name, String sha256, Integer page, boolean used) {
    }

    /** The admin's own pictures, in the order asked for; refuses a missing, foreign or expired one. */
    @Transactional(readOnly = true)
    public List<Kept> kept(List<Long> ids) {
        Instant now = clock.instant();
        return ids.stream().map(this::own).map(f -> {
            if (f.getExpiresAt().isBefore(now)) {
                throw new DomainException.Conflict(AiError.FILES_GONE);
            }
            return new Kept(f.getId(), f.getName(), f.getContentSha256(), f.getPage(), f.attached() || f.held(now));
        }).toList();
    }

    /** The admin's own pictures that no task has taken yet (a reopened screen shows them again). */
    @Transactional(readOnly = true)
    public List<FileDto> waiting() {
        return unused(actor.userId()).stream().map(FileDto::of).toList();
    }

    private List<AiFile> unused(long adminId) {
        Instant now = clock.instant();
        return files.findByAdminIdAndJobIdIsNullOrderByIdAsc(adminId).stream().filter(f -> !f.held(now)).toList();
    }

    /** Removes a picture, and the whole upload it came from when it is a PDF page: a half of an invoice is worse than none. */
    @Transactional
    public void delete(long id) {
        AiFile f = own(id);
        List<AiFile> gone = List.of(f);
        if (!f.attached()) {
            gone = files.findByAdminIdAndJobIdIsNullOrderByIdAsc(f.getAdminId()).stream()
                    .filter(x -> x.getUploadId().equals(f.getUploadId())).toList();
        }
        gone.forEach(x -> objects.removeQuietly(x.getObjectKey()));
        files.deleteAll(gone);
    }

    @Transactional(readOnly = true)
    public Content content(long id) {
        AiFile f = own(id);
        byte[] bytes = objects.get(f.getObjectKey());
        if (bytes == null) {
            throw new DomainException.NotFound(AiError.FILES_GONE);
        }
        return new Content(bytes, f.getMime());
    }

    /**
     * Gives the pictures to a task (in the transaction that creates it, so no worker can take the task before they are
     * its own). Refuses a missing, foreign, expired or already used picture and an empty or too long list.
     */
    @Transactional
    public int attach(Collection<Long> ids, long jobId) {
        return attach(actor.userId(), ids, jobId);
    }

    /** The same for a task started on the admin's behalf outside his request (a supply draft): his pictures only. */
    @Transactional
    public int attach(long adminId, Collection<Long> ids, long jobId) {
        Set<Long> wanted = new HashSet<>(ids == null ? List.of() : ids);
        if (wanted.isEmpty() || wanted.size() > MAX_IMAGES) {
            throw new DomainException.BadRequest(AiError.FILES_LIMIT, MAX_IMAGES);
        }
        List<AiFile> found = files.findByIdIn(wanted);
        Instant now = clock.instant();
        if (found.size() != wanted.size() || found.stream().anyMatch(f -> f.getAdminId() != adminId || f.attached())) {
            throw new DomainException.NotFound(AiError.FILE_NOT_FOUND);
        }
        if (found.stream().anyMatch(f -> f.getExpiresAt().isBefore(now))) {
            throw new DomainException.Conflict(AiError.FILES_GONE);
        }
        found.forEach(f -> f.attachTo(jobId));
        return found.size();
    }

    /** The pictures a task reads; a retry reads those of the task it repeats. Empty once they were deleted. */
    @Transactional(readOnly = true)
    public List<ImagePart> imagesOf(AiJob job, LongFunction<AiJob> byId) {
        AiJob at = job;
        for (int hop = 0; hop < 4 && at != null; hop++) {
            List<AiFile> own = files.findByJobIdOrderByIdAsc(at.getId());
            if (!own.isEmpty()) {
                return own.stream().map(this::image).filter(Objects::nonNull).toList();
            }
            at = at.getRetryOf() == null ? null : byId.apply(at.getRetryOf());
        }
        return List.of();
    }

    private ImagePart image(AiFile f) {
        byte[] bytes = objects.get(f.getObjectKey());
        return bytes == null ? null : new ImagePart(f.getMime(), bytes);
    }

    /**
     * Sets when these files are deleted (missing ids are skipped): a supply draft holds its invoice while it is open
     * and lets it go for {@link AiFile#KEEP} once it is accepted or deleted.
     */
    @Transactional
    public void keepUntil(Collection<Long> ids, Instant until) {
        if (ids != null && !ids.isEmpty()) {
            List<AiFile> found = files.findByIdIn(ids);
            found.forEach(f -> f.keepUntil(until));
            files.saveAll(found);
        }
    }

    /** Nothing holds these files any more: they live the usual {@link AiFile#KEEP} from now. */
    @Transactional
    public void release(Collection<Long> ids) {
        keepUntil(ids, clock.instant().plus(AiFile.KEEP));
    }

    /** Deletes the rows and objects past their time; returns how many. Called by the nightly job, repeated until none are left. */
    @Transactional
    public int purgeExpired() {
        int total = 0;
        List<AiFile> old;
        do {
            old = files.expired(clock.instant(), PageRequest.of(0, CLEAN_BATCH));
            old.forEach(f -> objects.removeQuietly(f.getObjectKey()));
            files.deleteAll(old);
            total += old.size();
        } while (old.size() == CLEAN_BATCH);
        return total;
    }

    private AiFile own(long id) {
        AiFile f = files.findById(id).orElseThrow(() -> new DomainException.NotFound(AiError.FILE_NOT_FOUND));
        if (f.getAdminId() != actor.userId()) {
            throw new DomainException.NotFound(AiError.FILE_NOT_FOUND);
        }
        return f;
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing in this JVM", e);
        }
    }

    private static String clean(String name) {
        String base = name == null ? "" : name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").trim();
        return base.isEmpty() ? "файл" : base;
    }
}
