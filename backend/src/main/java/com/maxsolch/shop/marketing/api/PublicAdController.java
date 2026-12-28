package com.maxsolch.shop.marketing.api;

import com.maxsolch.shop.analytics.app.ClientEventService;
import com.maxsolch.shop.analytics.app.StaffVisitors;
import com.maxsolch.shop.marketing.app.AdDtos.AdChoiceDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdChoiceInput;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchOpen;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchUpdate;
import com.maxsolch.shop.marketing.app.AdTouches;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Visits from ads, reported by the website and the Mini App. Open to anonymous visitors, limited per IP. */
@RestController
@RequestMapping("/api/public/ads")
@Tag(name = "Public ads", description = "Visits from ads")
public class PublicAdController {

    private final AdTouches touches;

    public PublicAdController(AdTouches touches) {
        this.touches = touches;
    }

    @PostMapping("/touch")
    @Operation(summary = "A page was opened from an ad: returns the key of the visit and what the link leads to")
    public AdTouchDto open(@RequestBody AdTouchOpen body, @RequestParam(defaultValue = "false") boolean miniApp,
                           @RequestHeader(value = "User-Agent", required = false) String userAgent,
                           @CookieValue(value = StaffVisitors.STAFF_COOKIE, required = false) String staff) {
        return touches.open(body, miniApp, !ClientEventService.isBot(userAgent) && !"1".equals(staff));
    }

    @PostMapping("/touch/{id}")
    @Operation(summary = "What happened next in the visit; an empty object ties it to the signed-in customer")
    public ResponseEntity<Void> update(@PathVariable String id, @RequestBody AdTouchUpdate body) {
        touches.update(id, body);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/choice")
    @Operation(summary = "May TikTok be told about this visitor: saves the answer, or returns the current one")
    public AdChoiceDto choose(@RequestBody AdChoiceInput body) {
        return touches.choose(body);
    }
}
