package com.maxsolch.shop.whatsnew.api;

import com.maxsolch.shop.platform.security.RequiredAdmin;
import com.maxsolch.shop.whatsnew.app.ReleaseNotePublishing;
import com.maxsolch.shop.whatsnew.app.ReleaseNotes;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNoteInput;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleaseNotesDto;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.ReleasesSeenInput;
import com.maxsolch.shop.whatsnew.app.WhatsNewDtos.UnseenReleasesDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * «Что нового»: what each release changed, for every admin. Publishing needs no higher right on purpose: the release
 * script signs in as the technical admin, who is a plain one; each publication is in the audit log.
 */
@RestController
@RequestMapping("/api/admin/whats-new")
@RequiredAdmin
@Tag(name = "Admin what's new", description = "Release notes for the admins")
@SecurityRequirement(name = "bearer-jwt")
public class AdminWhatsNewController {

    private final ReleaseNotes notes;
    private final ReleaseNotePublishing publishing;

    public AdminWhatsNewController(ReleaseNotes notes, ReleaseNotePublishing publishing) {
        this.notes = notes;
        this.publishing = publishing;
    }

    @GetMapping
    @Operation(summary = "Release notes, newest version first")
    public ReleaseNotesDto list(@RequestParam(required = false) Integer limit) {
        return notes.list(limit);
    }

    @GetMapping("/unseen")
    @Operation(summary = "How many notes this admin has not seen, for the banner")
    public UnseenReleasesDto unseen() {
        return notes.unseen();
    }

    @PostMapping("/seen")
    @Operation(summary = "This admin has seen the notes up to lastId")
    public ResponseEntity<Void> seen(@RequestBody ReleasesSeenInput body) {
        notes.markSeen(body.lastId());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{version}")
    @Operation(summary = "Publish the note of a release; again = correct its text")
    public ResponseEntity<Void> publish(@PathVariable String version, @RequestBody ReleaseNoteInput body) {
        publishing.publish(version, body);
        return ResponseEntity.noContent().build();
    }
}
