package com.example.LibraryEnd.controller;

import com.example.LibraryEnd.entity.History;
import com.example.LibraryEnd.repository.HistoryRepository;
import com.example.LibraryEnd.responsemodels.EmbeddedPage;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HistoryController {

    private final HistoryRepository histories;

    public HistoryController(HistoryRepository histories) {
        this.histories = histories;
    }

    @GetMapping("/api/histories/secure/mine")
    public EmbeddedPage<History> mine(JwtAuthenticationToken principal, @PageableDefault(size = 5) Pageable page) {
        var pagination = PageRequest.of(page.getPageNumber(), page.getPageSize());
        return EmbeddedPage.of("histories", histories.findBooksByUserEmail(principal.getName(), pagination));
    }
}
