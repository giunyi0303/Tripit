package com.tripit.purchase;
npm
import java.util.List;

import com.tripit.purchase.PurchaseRequestMapper.ExpiredReservation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PurchaseReservationExpiration {

    private static final int BATCH_SIZE = 100;

    private final PurchaseRequestMapper requests;
    private final PurchasePaymentService payments;

    @Scheduled(cron = "${tripit.purchase.reservation-expiration-cron:0 * * * * *}")
    public void expireUnpaidReservations() {
        long afterRequestId = 0;
        List<ExpiredReservation> reservations;
        do {
            reservations = requests.findExpiredReservations(afterRequestId, BATCH_SIZE);
            for (ExpiredReservation reservation : reservations) {
                try {
                    payments.expireReservation(reservation);
                } catch (RuntimeException exception) {
                    log.warn("Could not process purchase reservation expiration: requestId={}",
                            reservation.requestId(), exception);
                }
                afterRequestId = reservation.requestId();
            }
        } while (reservations.size() == BATCH_SIZE);
    }
}
