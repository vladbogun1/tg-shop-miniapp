package com.maxsolch.shop.mail.api;

import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.mail.app.TestLetter;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The shop's mailbox in the settings: is it set up, does it send. */
@RestController
@RequestMapping("/api/admin/mail")
@RequiredAdmin
@Tag(name = "Admin Mail", description = "The mailbox the shop writes to customers from")
@SecurityRequirement(name = "bearer-jwt")
public class AdminMailController {

    public record TestRequest(@Size(max = 254) String to) {
    }

    private final Mailer mailer;
    private final TestLetter test;

    public AdminMailController(Mailer mailer, TestLetter test) {
        this.mailer = mailer;
        this.test = test;
    }

    @GetMapping
    @Operation(summary = "Is the mailbox set up, letters waiting and given up, the last error")
    public Mailer.Status mailStatus() {
        return mailer.status();
    }

    @PostMapping("/test")
    @Operation(summary = "Send a test letter now (to = empty: to the shop's own mailbox) and return the server's answer")
    public Mailer.Sent sendTestMail(@Valid @RequestBody(required = false) TestRequest body) {
        return test.send(body == null ? null : body.to());
    }
}
