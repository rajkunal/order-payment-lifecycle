package com.nova.payment.service;

import com.nova.payment.domain.OrderStatus;
import com.nova.payment.dto.CreateOrderRequest;
import com.nova.payment.dto.OrderResponse;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.exception.OrderNotFoundException;
import com.nova.payment.mapper.OrderMapper;
import com.nova.payment.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request) {
        ZoneId.of(request.restaurantTimezone());

        OrderEntity order = OrderEntity.builder()
                .amount(request.amount())
                .currency(request.currency().toUpperCase())
                .restaurantId(request.restaurantId())
                .restaurantTimezone(request.restaurantTimezone())
                .status(OrderStatus.CREATED)
                .build();

        order = orderRepository.save(order);
        log.info("Created order={} amount={} currency={} restaurant={}",
                order.getId(), order.getAmount(), order.getCurrency(), order.getRestaurantId());

        return orderMapper.toOrderResponse(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId) {
        OrderEntity order = orderRepository.findByIdWithFullHistory(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
        return orderMapper.toOrderResponse(order);
    }
}
