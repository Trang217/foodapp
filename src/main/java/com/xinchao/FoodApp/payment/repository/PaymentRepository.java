package com.xinchao.FoodApp.payment.repository;

import com.xinchao.FoodApp.payment.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findFirstByOrder_IdOrderByIdDesc(Long orderId);
    Optional<Payment> findByTransactionId(String transactionId);
}
