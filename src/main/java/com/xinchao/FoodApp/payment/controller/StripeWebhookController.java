package com.xinchao.FoodApp.payment.controller;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.net.Webhook;
import com.xinchao.FoodApp.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


/*
Receive the result of payment
* */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/stripe/webhook")
@Slf4j
public class StripeWebhookController {
    private final PaymentService paymentService;
    @Value("${stripe.webhook.secret}")
    private String webhookSecret;

    @PostMapping
    public ResponseEntity<String> handleWebhook(@RequestBody String payload,
                                                @RequestHeader("Stripe-Signature") String signature){

        Event event;
        try {
            event  = Webhook.constructEvent(
                    payload,
                    signature,
                    webhookSecret
            );

        } catch(SignatureVerificationException e) {
            return ResponseEntity.badRequest()
                    .body("Invalid Stripe signature");
        }

        String eventType = event.getType();
        log.info("Stripe webhook received: {}", eventType);

        if ("payment_intent.succeeded".equals(eventType)
                || "payment_intent.payment_failed".equals(eventType)
                || "payment_intent.canceled".equals(eventType)
                || "payment_intent.processing".equals(eventType)) {

            var stripeObject = event.getDataObjectDeserializer()
                    .getObject()
                    .orElse(null);

            if (!(stripeObject instanceof PaymentIntent paymentIntent)) {
                log.error("Cannot deserialize PaymentIntent");
                return ResponseEntity.internalServerError()
                        .body("Cannot read PaymentIntent");
            }

            paymentService.updatePaymentForOrder(paymentIntent);
        }

        return ResponseEntity.ok("Received");
    }
}
