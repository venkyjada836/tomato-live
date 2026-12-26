
package com.tomato.dispatch;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
public class DispatchRetryScheduler {

    private final DispatchJobRepository dispatchJobRepository;
    private final DispatchService dispatchService;

    public DispatchRetryScheduler(
            DispatchJobRepository dispatchJobRepository,
            DispatchService dispatchService
    ) {
        this.dispatchJobRepository = dispatchJobRepository;
        this.dispatchService = dispatchService;
    }

    @Scheduled(fixedDelay = 10000)
    public void retryPendingDispatchJobs() {

        List<DispatchJob> pendingJobs =
                dispatchJobRepository.findByStatus("PENDING");

        for (DispatchJob job : pendingJobs) {

            UUID orderId = job.getOrder().getId();

            try {
                dispatchService.dispatchOrder(orderId);
            } catch (Exception exception) {
                System.err.println(
                        "Dispatch retry failed for order "
                                + orderId + ": "
                                + exception.getMessage()
                );
            }
        }
    }
}
