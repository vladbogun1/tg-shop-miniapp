package com.maxsolch.shop.ai.app;

import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.AiFeature;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.domain.AiJob;
import com.maxsolch.shop.ai.domain.JobMode;
import com.maxsolch.shop.ai.domain.JobStatus;
import com.maxsolch.shop.ai.domain.PicturePart;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.platform.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Several looks at the same pictures of a supplier's document. Each look is a task of its own with the list of the parts
 * it was given, so the files are not handed from one task to another. The key of a look is stable: asking for it again
 * after a crash finds the task, finished or not, and never pays twice. Started by the server for the owner of the
 * pictures; the limits and the switches are those of every task.
 */
@Service
public class AiDocumentReads {

    /** Tasks of supplies; {@code AiJobClaims} runs at most two of them at once, so one slot stays for everything else. */
    public static final String SUBJECT = "SUPPLY_V4";
    public static final int MAX_PARTS = AiFiles.MAX_IMAGES;

    /** @param key the look: supply, document, revision, pass and number; also the object of the task */
    public record Look(String key, List<PicturePart> parts, boolean thorough, String prompt, String promptVersion) {
    }

    /** QUEUED — no one has begun it yet. */
    public enum State { QUEUED, RUNNING, DONE, FAILED }

    /** @param reason of a failure, a code of {@link AiError} or the verdict of the check of the answer */
    public record Outcome(State state, String answer, String reason, String step) {
    }

    private final AiJobLifecycle lifecycle;
    private final AiJobReads reads;
    private final AiLimits limits;
    private final AiPolicy policy;
    private final AiAgent agent;
    private final AiFileRepository files;
    private final AiPictures pictures;

    public AiDocumentReads(AiJobLifecycle lifecycle, AiJobReads reads, AiLimits limits, AiPolicy policy, AiAgent agent,
                           AiFileRepository files, AiPictures pictures) {
        this.lifecycle = lifecycle;
        this.reads = reads;
        this.limits = limits;
        this.policy = policy;
        this.agent = agent;
        this.files = files;
        this.pictures = pictures;
    }

    /** The task of this look, started now or earlier. Its own transaction: a refusal does not doom the caller's. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long start(long ownerId, Look look) {
        Optional<AiJobDto> same = reads.byKey(ownerId, look.key(), false);
        if (same.isPresent()) {
            return same.get().id();
        }
        if (look.parts().isEmpty() || look.parts().size() > MAX_PARTS) {
            throw new DomainException.BadRequest(AiError.FILES_LIMIT, MAX_PARTS);
        }
        if (!agent.configured()) {
            throw new DomainException.Unavailable(AiError.NOT_CONFIGURED);
        }
        if (!policy.enabled() || !policy.featureOn(AiFeature.SUPPLY_EXTRACT)) {
            throw new DomainException.Conflict(AiError.DISABLED);
        }
        List<AiFile> own = own(ownerId, look.parts());
        JobMode mode = look.thorough() ? JobMode.THOROUGH : JobMode.NORMAL;
        AiJobs.CreateJob job = new AiJobs.CreateJob(AiFeature.SUPPLY_EXTRACT, SUBJECT, look.key(), null, mode,
                look.thorough() ? "high" : "low", look.parts().size(), look.prompt(), look.promptVersion());
        AiJobs.validate(job, look.key());
        limits.preflight(job.feature(), mode, job.researchItems());
        AiJob created = lifecycle.insert(new AiJob.Spec(job.feature(), ownerId, SUBJECT, job.subjectId(), null, mode, job.effort(),
                job.researchItems(), job.promptVersion(), look.key(), null), look.prompt(), pictures.json(look.parts()));
        // no longer «uploaded and not used»: the upload screen does not offer them again
        own.stream().filter(f -> !f.attached()).forEach(f -> f.attachTo(created.getId()));
        return created.getId();
    }

    @Transactional(readOnly = true)
    public Outcome outcome(long jobId, long ownerId) {
        AiJobDto j = reads.read(jobId, ownerId, false).orElse(null);
        if (j == null) {
            return new Outcome(State.FAILED, null, AiError.JOB_NOT_FOUND.name(), null);
        }
        if (j.status().active()) {
            return new Outcome(j.status() == JobStatus.QUEUED ? State.QUEUED : State.RUNNING, null, null, j.step());
        }
        return j.status() == JobStatus.DONE && j.answer() != null
                ? new Outcome(State.DONE, j.answer(), null, null)
                : new Outcome(State.FAILED, null, j.errorCode() == null ? j.status().name() : j.errorCode(), null);
    }

    /** Asks the task to stop; a finished one is left alone. */
    @Transactional
    public void cancel(long jobId) {
        reads.source(jobId).filter(s -> s.job().getStatus().active()).ifPresent(s -> lifecycle.requestCancel(jobId));
    }

    private List<AiFile> own(long ownerId, List<PicturePart> parts) {
        Set<Long> ids = parts.stream().map(PicturePart::fileId).collect(Collectors.toSet());
        List<AiFile> found = files.findByIdIn(ids);
        if (found.size() != ids.size()) {
            throw new DomainException.Conflict(AiError.FILES_GONE);
        }
        if (found.stream().anyMatch(f -> f.getAdminId() != ownerId)) {
            throw new DomainException.NotFound(AiError.FILE_NOT_FOUND);
        }
        return found;
    }
}
