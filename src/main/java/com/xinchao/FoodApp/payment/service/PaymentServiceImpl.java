package com.xinchao.FoodApp.payment.service;

import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.param.PaymentIntentCreateParams;
import com.xinchao.FoodApp.auth_users.entity.User;
import com.xinchao.FoodApp.auth_users.services.UserService;
import com.xinchao.FoodApp.email_notification.dtos.NotificationDTO;
import com.xinchao.FoodApp.email_notification.service.NotificationService;
import com.xinchao.FoodApp.enums.OrderStatus;
import com.xinchao.FoodApp.enums.PaymentGateway;
import com.xinchao.FoodApp.enums.PaymentStatus;
import com.xinchao.FoodApp.exceptions.BadRequestException;
import com.xinchao.FoodApp.exceptions.NotFoundException;
import com.xinchao.FoodApp.order.entity.Order;
import com.xinchao.FoodApp.order.repository.OrderRepository;
import com.xinchao.FoodApp.payment.dtos.PaymentDTO;
import com.xinchao.FoodApp.payment.entity.Payment;
import com.xinchao.FoodApp.payment.repository.PaymentRepository;
import com.xinchao.FoodApp.response.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService{
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;
    private final TemplateEngine templateEngine;
    private final ModelMapper modelMapper;
    private final UserService userService;

    @Value("${stripe.api.secret.key}")
    private String secretKey;

    @Value("${frontend.base.url}")
    private String frontendBaseUrl;

    @Transactional
    @Override
    public Response<?> inititalizePayment(PaymentDTO paymentDTO) {
        log.info("inside inititalizePayment");
        Stripe.apiKey = secretKey;
        // check if order is real
        Long orderId = paymentDTO.getOrderId();

        if (orderId == null) {
            throw new BadRequestException("Order ID is required");
        }

        Order order = orderRepository.findByIdForPayment(orderId)
                .orElseThrow(() -> new NotFoundException("Order not found"));
        // check if order belongs to user
        User customer = userService.getCurrentLogInUser();
        if(!order.getUser().getId().equals(customer.getId())){
            throw new BadRequestException("This order does not belong to you");
        }
        // check if payment already made
        if(order.getPaymentStatus() == PaymentStatus.COMPLETED){
            throw new BadRequestException("Payment already made");
        }
       //check if amount exists
        if(paymentDTO.getAmount() == null){
            throw new BadRequestException("Amount is null");
        }

        if(order.getTotalAmount().compareTo(paymentDTO.getAmount()) != 0){
            throw new BadRequestException("Payment amount does not match order total, please contact customer service");
        }

        try{
            // check if payment is already issue
            Optional<Payment> existingPayment = paymentRepository.findFirstByOrder_IdOrderByIdDesc(orderId);
            if(existingPayment.isPresent()){
                Payment payment = existingPayment.get();

                if(payment.getTransactionId() == null){
                    throw new BadRequestException("Payment has no transactionId");
                }

                PaymentIntent existingIntent = PaymentIntent.retrieve(payment.getTransactionId());
                String status = existingIntent.getStatus();

                // validate if it belongs to this order
                boolean validOrder = String.valueOf(orderId).equals(existingIntent.getMetadata().get("orderId"));
                boolean validAmount = existingIntent.getAmount() != null && existingIntent.getAmount()
                        .equals(paymentDTO.getAmount().multiply(BigDecimal.valueOf(100)).longValueExact());

                boolean validCurrency ="eur".equalsIgnoreCase(existingIntent.getCurrency());

                if(!validOrder || !validAmount || !validCurrency){
                    throw new BadRequestException("Existing Stripe payment does not match order");
                }

                if("requires_payment_method".equals(status) || "requires_confirmation".equals(status)
                        || "requires_action".equals(status))
                {
                    if(payment.getPaymentStatus() == PaymentStatus.COMPLETED){
                        throw new BadRequestException("Payment had completed");
                    }

                    payment.setPaymentStatus(PaymentStatus.PENDING);
                    paymentRepository.save(payment);

                    return Response.builder()
                            .statusCode(HttpStatus.OK.value())
                            .message("Existing payment")
                            .data(existingIntent.getClientSecret())
                            .build();
                }

                if("processing".equals(status)|| "succeeded".equals(status) || "requires_capture".equals(status))
                {
                    throw new BadRequestException("Payment already processing or completed");
                }

                if ("canceled".equals(status)){
                    payment.setPaymentStatus(PaymentStatus.FAILED);
                    paymentRepository.save(payment);
                } else {
                    throw new BadRequestException("Stripe unsupported");
                }
            }

            PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                    .setAmount(paymentDTO.getAmount().multiply(BigDecimal.valueOf(100)).longValueExact())
                    .setCurrency("eur")
                    .putMetadata("orderId", String.valueOf(orderId))
                    .build();
            PaymentIntent intent = PaymentIntent.create(params);
            String frontendSecret = intent.getClientSecret();

            Payment payment = Payment.builder()
                    .order(order)
                    .amount(paymentDTO.getAmount())
                    .transactionId(intent.getId())
                    .paymentGateway(PaymentGateway.STRIPE)
                    .paymentStatus(PaymentStatus.PENDING)
                    .build();
            paymentRepository.save(payment);

            return Response.builder()
                    .statusCode(HttpStatus.OK.value())
                    .message("success")
                    .data(frontendSecret)
                    .build();

        }catch(StripeException ex){
            log.error("stripe error", ex);
            throw new RuntimeException("Error creating payment unique transaction id", ex);
        }
    }

    @Transactional
    @Override
    public void updatePaymentForOrder(PaymentIntent paymentIntent) {
        log.info("inside updatePaymentForOrder");

        Payment payment = paymentRepository.findByTransactionId(paymentIntent.getId())
                .orElseThrow(() -> new NotFoundException("Payment not found"));

        Order order = orderRepository.findByIdForPayment(payment.getOrder().getId())
                .orElseThrow(() -> new NotFoundException("Order not found"));

        // check order is correct

        boolean isOrderValid =String.valueOf(order.getId()).equals(paymentIntent.getMetadata().get("orderId"));
        Long amount = order.getTotalAmount().multiply(BigDecimal.valueOf(100)).longValueExact();
        boolean isValidAmount = paymentIntent.getAmount() != null && paymentIntent.getAmount().equals(amount);
        boolean isValidCurrency ="eur".equalsIgnoreCase(paymentIntent.getCurrency());

        if(!isOrderValid || !isValidAmount || !isValidCurrency){
            throw new BadRequestException("Stripe payment does not match order");
        }

        if(payment.getPaymentStatus() == PaymentStatus.COMPLETED){
            return;
        }

        String status = paymentIntent.getStatus();

        if ("succeeded".equals(status)){
            payment.setPaymentStatus(PaymentStatus.COMPLETED);
            payment.setPaymentDate(LocalDateTime.now());
            payment.setFailureReasons(null);
            paymentRepository.save(payment);

            order.setOrderStatus(OrderStatus.CONFIRMED);
            order.setPaymentStatus(PaymentStatus.COMPLETED);
            orderRepository.save(order);

            // prepare the context
            Context context = new Context(Locale.getDefault());
            context.setVariable("customerName", order.getUser().getName() );
            context.setVariable("orderId", order.getId());
            context.setVariable("currentYear", Year.now().getValue());
            context.setVariable("totalAmount", order.getTotalAmount() );

            context.setVariable("transactionId", paymentIntent.getId());
            context.setVariable("paymentDay", LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM dd, yyyy hh:mm a")));
            context.setVariable("frontendBaseUrl", frontendBaseUrl);

            String emailBody = templateEngine.process("payment-success", context);
            notificationService.sendEmail(
                    NotificationDTO.builder()
                            .recipient(order.getUser().getEmail())
                            .subject("Payment Successful - Order #" + order.getId())
                            .body(emailBody)
                            .isHtml(true)
                            .build()
            );
        }else if("canceled".equals(status)){
            if (payment.getPaymentStatus() == PaymentStatus.FAILED) {
                return;
            }
            payment.setPaymentStatus(PaymentStatus.FAILED);
            payment.setFailureReasons("Payment canceled");
            paymentRepository.save(payment);

            order.setPaymentStatus(PaymentStatus.FAILED);
            orderRepository.save(order);

            Context context = new Context(Locale.getDefault());

            context.setVariable("customerName", order.getUser().getName());
            context.setVariable("orderId", order.getId());
            context.setVariable("currentYear", Year.now().getValue());
            context.setVariable("totalAmount", order.getTotalAmount());
            context.setVariable("frontendBaseUrl", frontendBaseUrl);

            context.setVariable("failureReason",  "Payment canceled");
            String emailBody = templateEngine.process("payment-failed", context);
            notificationService.sendEmail(
                    NotificationDTO.builder()
                            .recipient(order.getUser().getEmail())
                            .subject("Payment failed - Order #" + order.getId())
                            .body(emailBody)
                            .isHtml(true)
                            .build()
            );
        }else if ("processing".equals(status)){
            payment.setPaymentStatus(PaymentStatus.PROCESSING);
            paymentRepository.save(payment);
        }else if ("requires_payment_method".equals(status)){
            payment.setPaymentStatus(PaymentStatus.FAILED);
            if (paymentIntent.getLastPaymentError() != null) {
                payment.setFailureReasons(paymentIntent.getLastPaymentError().getMessage());
            }
            paymentRepository.save(payment);

            order.setPaymentStatus(PaymentStatus.FAILED);
            orderRepository.save(order);
        } else {
            log.info("Stripe payment status: {}", status);
        }
    }

    @Override
    public Response<List<PaymentDTO>> getAllPayments() {
        log.info("inside getAllPayments");
        List<Payment> payments = paymentRepository.findAll();

        List<PaymentDTO> paymentDTOS = payments.stream()
                .map(payment -> modelMapper.map(payment, PaymentDTO.class))
                .toList();

        paymentDTOS.forEach(payment -> {
            payment.setUser(null);
            payment.setOrder(null);
        });

        return Response.<List<PaymentDTO>>builder()
                .statusCode(HttpStatus.OK.value())
                .message("")
                .data(paymentDTOS)
                .build();
    }

    @Override
    public Response<PaymentDTO> getPaymentById(Long paymentId) {
        log.info("inside getPaymentById");
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(()-> new NotFoundException("payment not found"));

        PaymentDTO paymentDTO = modelMapper.map(payment, PaymentDTO.class);
        paymentDTO.getUser().setRoles(null);
        paymentDTO.getOrder().setUser(null);
        paymentDTO.getOrder().getOrderItems().forEach(item -> item.getMenu().setReviews(null));


        return Response.<PaymentDTO>builder()
                .statusCode(HttpStatus.OK.value())
                .message("")
                .data(paymentDTO)
                .build();
    }
}