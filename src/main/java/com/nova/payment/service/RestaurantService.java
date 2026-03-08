package com.nova.payment.service;

import com.nova.payment.dto.CreateRestaurantRequest;
import com.nova.payment.dto.RestaurantResponse;
import com.nova.payment.dto.UpdateRestaurantRequest;
import com.nova.payment.entity.RestaurantEntity;
import com.nova.payment.exception.RestaurantNotFoundException;
import com.nova.payment.repository.RestaurantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class RestaurantService {

    private final RestaurantRepository restaurantRepository;

    @Transactional
    public RestaurantResponse createRestaurant(CreateRestaurantRequest request) {
        ZoneId.of(request.timezone()); // validate timezone
        RestaurantEntity entity = RestaurantEntity.builder()
                .id(request.id())
                .name(request.name())
                .timezone(request.timezone())
                .build();
        entity = restaurantRepository.save(entity);
        log.info("Created restaurant={} timezone={}", entity.getId(), entity.getTimezone());
        return toResponse(entity);
    }

    @Transactional(readOnly = true)
    public RestaurantResponse getRestaurant(String id) {
        RestaurantEntity entity = restaurantRepository.findById(id)
                .orElseThrow(() -> new RestaurantNotFoundException(id));
        return toResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<RestaurantResponse> listRestaurants(Pageable pageable) {
        Page<RestaurantEntity> page = restaurantRepository.findAll(pageable);
        return page.getContent().stream().map(this::toResponse).toList();
    }

    @Transactional
    public RestaurantResponse updateRestaurant(String id, UpdateRestaurantRequest request) {
        RestaurantEntity entity = restaurantRepository.findById(id)
                .orElseThrow(() -> new RestaurantNotFoundException(id));
        if (request.name() != null) {
            entity.setName(request.name());
        }
        if (request.timezone() != null) {
            ZoneId.of(request.timezone()); // validate
            entity.setTimezone(request.timezone());
        }
        entity = restaurantRepository.save(entity);
        log.info("Updated restaurant={}", id);
        return toResponse(entity);
    }

    @Transactional
    public void deleteRestaurant(String id) {
        if (!restaurantRepository.existsById(id)) {
            throw new RestaurantNotFoundException(id);
        }
        restaurantRepository.deleteById(id);
        log.info("Deleted restaurant={}", id);
    }

    @Transactional(readOnly = true)
    public String getTimezone(String restaurantId) {
        return restaurantRepository.findById(restaurantId)
                .map(RestaurantEntity::getTimezone)
                .orElse(null);
    }

    private RestaurantResponse toResponse(RestaurantEntity entity) {
        return new RestaurantResponse(
                entity.getId(),
                entity.getName(),
                entity.getTimezone(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
