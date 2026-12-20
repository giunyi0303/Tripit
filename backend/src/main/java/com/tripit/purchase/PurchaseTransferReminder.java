package com.tripit.purchase;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PurchaseTransferReminder {

    private final PurchaseTransferMapper transfers;
    private final PurchaseNotifications notifications;

    @Scheduled(cron = "${tripit.purchase.transfer-reminder-cron:0 * * * * *}")
    @Transactional
    public void notifySellers() {
        for (var candidate : transfers.findUpcomingTransfers()) {
            if (transfers.markReminderSent(candidate.requestId()) == 1) {
                notifications.store(candidate.sellerId(), candidate.productId(), candidate.requestId(),
                        PurchaseNotifications.Kind.PURCHASE_TRANSFER_DUE);
            }
        }
    }
}
