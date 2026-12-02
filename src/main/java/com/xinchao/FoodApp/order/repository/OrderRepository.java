package com.xinchao.FoodApp.order.repository;

import com.xinchao.FoodApp.auth_users.entity.User;
import com.xinchao.FoodApp.enums.OrderStatus;
import com.xinchao.FoodApp.order.entity.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    Page<Order> findByOrderStatus(OrderStatus orderStatus, Pageable pageable);

    List<Order> findByUserOrderByOrderDateDesc(User user);

    @Query("SELECT COUNT(DISTINCT o.user.id) FROM Order o")
    long countDistinctUsers();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o from Order o  WHERE o.id = :id")
    Optional<Order>findByIdForPayment(@Param("id") Long id);
}
