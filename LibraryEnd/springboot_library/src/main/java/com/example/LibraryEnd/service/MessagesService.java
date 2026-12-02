package com.example.LibraryEnd.service;

import com.example.LibraryEnd.entity.Message;
import com.example.LibraryEnd.repository.MessageRepository;
import com.example.LibraryEnd.requestmodels.AdminQuestionRequest;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class MessagesService {

    private final MessageRepository messages;

    public MessagesService(MessageRepository messages) {
        this.messages = messages;
    }

    public void postMessage(String title, String question, String subject) {
        Message message = new Message(title.strip(), question.strip());
        message.setUserEmail(subject);
        messages.save(message);
    }

    public void putMessage(AdminQuestionRequest request, String subject) {
        Message message = messages.findByIdForUpdate(request.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Message not found"));
        if (message.isClosed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This message already has a response");
        }
        message.setAdminEmail(subject);
        message.setResponse(request.response().strip());
        message.setClosed(true);
    }
}
