package com.tomato.dispatch;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Puts work back on the queue: expired offers, and orders that found no rider earlier. */
@Component
public class DispatchScheduler {

    private final DispatchRepository repository;
    private final DispatchPublisher publisher;

    public DispatchScheduler(DispatchRepository repository, DispatchPublisher publisher) {
        this.repository = repository;
        this.publisher = publisher;
    }

    @Scheduled(fixedDelay = 1000)
    public void moveExpiredOffers() {
        repository.expireOffers().forEach(publisher::publish);
    }

    @Scheduled(fixedDelay = 1000)
    public void retryDueJobs() {
        repository.claimDueJobs().forEach(publisher::publish);
    }
}
