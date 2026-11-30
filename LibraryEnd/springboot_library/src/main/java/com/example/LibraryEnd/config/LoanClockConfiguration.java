package com.example.LibraryEnd.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LoanClockConfiguration {

    @Bean
    Clock loanClock(@Value("${library.loans.zone:UTC}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
