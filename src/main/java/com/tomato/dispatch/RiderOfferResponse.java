package com.tomato.dispatch;

import java.util.UUID;

public record RiderOfferResponse(
        UUID offer_id,
        UUID order_id
) {
    public static RiderOfferResponse from(RiderOffer offer) {
        return new RiderOfferResponse(
                offer.getId(),
                offer.getOrder().getId()
        );
    }
}