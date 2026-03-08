package com.nova.payment.controller;

import com.nova.payment.dto.ApiResponse;
import com.nova.payment.dto.CreateRestaurantRequest;
import com.nova.payment.dto.RestaurantResponse;
import com.nova.payment.dto.UpdateRestaurantRequest;
import com.nova.payment.exception.RestaurantNotFoundException;
import com.nova.payment.service.RestaurantService;
import com.nova.payment.util.CorrelationIdHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.DateTimeException;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/restaurants")
@RequiredArgsConstructor
@Tag(name = "Restaurants", description = "Restaurant master CRUD endpoints")
public class RestaurantController {

    private final RestaurantService restaurantService;

    @PostMapping
    @Operation(summary = "Create a new restaurant")
    public ResponseEntity<ApiResponse<RestaurantResponse>> createRestaurant(
            @Valid @RequestBody CreateRestaurantRequest request) {
        log.info("POST /restaurants id={} timezone={}", request.id(), request.timezone());
        try {
            RestaurantResponse restaurant = restaurantService.createRestaurant(request);
            log.info("POST /restaurants completed id={}", restaurant.id());
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(ApiResponse.ok(restaurant, CorrelationIdHolder.get()));
        } catch (DateTimeException e) {
            log.warn("POST /restaurants invalid timezone={}", request.timezone());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(ApiResponse.error("INVALID_TIMEZONE", e.getMessage(), CorrelationIdHolder.get()));
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get restaurant by ID")
    public ResponseEntity<ApiResponse<RestaurantResponse>> getRestaurant(
            @Parameter(description = "Restaurant ID") @PathVariable String id) {
        log.info("GET /restaurants/{}", id);
        RestaurantResponse restaurant = restaurantService.getRestaurant(id);
        return ResponseEntity.ok(ApiResponse.ok(restaurant, CorrelationIdHolder.get()));
    }

    @GetMapping
    @Operation(summary = "List all restaurants")
    public ResponseEntity<ApiResponse<List<RestaurantResponse>>> listRestaurants(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        log.info("GET /restaurants page={} size={}", page, size);
        List<RestaurantResponse> restaurants = restaurantService.listRestaurants(
                PageRequest.of(page, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.ok(restaurants, CorrelationIdHolder.get()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update restaurant")
    public ResponseEntity<ApiResponse<RestaurantResponse>> updateRestaurant(
            @Parameter(description = "Restaurant ID") @PathVariable String id,
            @Valid @RequestBody UpdateRestaurantRequest request) {
        log.info("PUT /restaurants/{}", id);
        try {
            RestaurantResponse restaurant = restaurantService.updateRestaurant(id, request);
            return ResponseEntity.ok(ApiResponse.ok(restaurant, CorrelationIdHolder.get()));
        } catch (RestaurantNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.error("RESTAURANT_NOT_FOUND", e.getMessage(), CorrelationIdHolder.get()));
        } catch (DateTimeException e) {
            log.warn("PUT /restaurants/{} invalid timezone={}", id, request.timezone());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(ApiResponse.error("INVALID_TIMEZONE", e.getMessage(), CorrelationIdHolder.get()));
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete restaurant")
    public ResponseEntity<?> deleteRestaurant(
            @Parameter(description = "Restaurant ID") @PathVariable String id) {
        log.info("DELETE /restaurants/{}", id);
        try {
            restaurantService.deleteRestaurant(id);
            return ResponseEntity.noContent().build();
        } catch (RestaurantNotFoundException e) {
            log.warn("DELETE /restaurants/{} restaurant not found", id);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.error("RESTAURANT_NOT_FOUND", e.getMessage(), CorrelationIdHolder.get()));
        }
    }
}
