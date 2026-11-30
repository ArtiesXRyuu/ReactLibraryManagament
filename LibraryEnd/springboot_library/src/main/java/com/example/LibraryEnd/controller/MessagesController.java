package com.example.LibraryEnd.controller;

import com.example.LibraryEnd.entity.Message;
import com.example.LibraryEnd.repository.MessageRepository;
import com.example.LibraryEnd.requestmodels.AdminQuestionRequest;
import com.example.LibraryEnd.responsemodels.EmbeddedPage;
import com.example.LibraryEnd.service.MessagesService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/messages/secure")
public class MessagesController {

    private final MessagesService messagesService;
    private final MessageRepository messages;

    public MessagesController(MessagesService messagesService, MessageRepository messages) {
        this.messagesService = messagesService;
        this.messages = messages;
    }

    @GetMapping("/mine")
    public EmbeddedPage<OwnMessage> mine(JwtAuthenticationToken principal, @PageableDefault(size = 5) Pageable page) {
        var pagination = PageRequest.of(page.getPageNumber(), page.getPageSize());
        return EmbeddedPage.of("messages", messages.findByUserEmail(principal.getName(), pagination).map(OwnMessage::from));
    }

    @GetMapping("/admin/queue")
    public EmbeddedPage<OwnMessage> adminQueue(@PageableDefault(size = 5) Pageable page) {
        var pagination = PageRequest.of(page.getPageNumber(), page.getPageSize(), Sort.by("id").descending());
        return EmbeddedPage.of("messages", messages.findByClosed(false, pagination).map(OwnMessage::from));
    }

    @PostMapping("/add/message")
    public void postMessage(JwtAuthenticationToken principal, @Valid @RequestBody NewMessage request) {
        messagesService.postMessage(request.title(), request.question(), principal.getName());
    }

    @PutMapping("/admin/message")
    public void putMessage(JwtAuthenticationToken principal, @Valid @RequestBody AdminQuestionRequest request) {
        messagesService.putMessage(request, principal.getName());
    }

    public record NewMessage(
            @NotBlank @Size(max = 45) String title,
            @NotBlank @Size(max = 5000) String question) {}

    public record OwnMessage(Long id, String title, String question, String response, boolean closed) {
        static OwnMessage from(Message message) {
            return new OwnMessage(message.getId(), message.getTitle(), message.getQuestion(),
                    message.getResponse(), message.isClosed());
        }
    }
}
