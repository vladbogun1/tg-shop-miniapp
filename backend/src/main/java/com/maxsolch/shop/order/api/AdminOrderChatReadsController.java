package com.maxsolch.shop.order.api;

import com.maxsolch.shop.order.app.AdminChatReads;
import com.maxsolch.shop.order.app.AdminOrderQueries;
import com.maxsolch.shop.order.app.ChatReadDto;
import com.maxsolch.shop.platform.security.RequiredAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** «Прочитано» in the order chats: every admin has their own. */
@RestController
@RequestMapping("/api/admin/orders")
@RequiredAdmin
@Tag(name = "Admin Order Chat Reads", description = "What the acting admin has read in the order chats")
@SecurityRequirement(name = "bearer-jwt")
public class AdminOrderChatReadsController {

    private final AdminOrderQueries queries;
    private final AdminChatReads reads;

    public AdminOrderChatReadsController(AdminOrderQueries queries, AdminChatReads reads) {
        this.queries = queries;
        this.reads = reads;
    }

    @GetMapping("/unread-count")
    @Operation(summary = "Customer messages unread for the acting admin across all orders")
    public Map<String, Long> unreadCount() {
        return Map.of("count", reads.totalUnread());
    }

    @PostMapping("/read-all")
    @Operation(summary = "Mark ALL customer messages read for the acting admin")
    public Map<String, Integer> readAll() {
        return Map.of("marked", reads.markAllRead());
    }

    @GetMapping("/{id}/messages/read")
    @Operation(summary = "How far the acting admin has read the chat")
    public ChatReadDto readMark(@PathVariable String id) {
        return new ChatReadDto(reads.lastRead(queries.load(id).getId()));
    }

    @PostMapping("/{id}/messages/read")
    @Operation(summary = "Mark customer messages as read by the acting admin (the customer sees them as seen)")
    public ResponseEntity<Void> markRead(@PathVariable String id) {
        reads.markRead(queries.load(id).getId());
        return ResponseEntity.noContent().build();
    }
}
