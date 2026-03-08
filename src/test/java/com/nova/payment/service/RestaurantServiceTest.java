package com.nova.payment.service;

import com.nova.payment.dto.CreateRestaurantRequest;
import com.nova.payment.dto.RestaurantResponse;
import com.nova.payment.dto.UpdateRestaurantRequest;
import com.nova.payment.entity.RestaurantEntity;
import com.nova.payment.exception.RestaurantNotFoundException;
import com.nova.payment.repository.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RestaurantServiceTest {

    @Mock
    private RestaurantRepository restaurantRepository;

    private RestaurantService service;

    @BeforeEach
    void setUp() {
        service = new RestaurantService(restaurantRepository);
    }

    @Test
    void shouldCreateRestaurant() {
        CreateRestaurantRequest request = new CreateRestaurantRequest("r1", "NYC", "America/New_York");
        RestaurantEntity saved = RestaurantEntity.builder()
                .id("r1")
                .name("NYC")
                .timezone("America/New_York")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
        when(restaurantRepository.save(any(RestaurantEntity.class))).thenReturn(saved);

        RestaurantResponse response = service.createRestaurant(request);

        assertThat(response.id()).isEqualTo("r1");
        assertThat(response.name()).isEqualTo("NYC");
        assertThat(response.timezone()).isEqualTo("America/New_York");

        ArgumentCaptor<RestaurantEntity> captor = ArgumentCaptor.forClass(RestaurantEntity.class);
        verify(restaurantRepository).save(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo("r1");
        assertThat(captor.getValue().getTimezone()).isEqualTo("America/New_York");
    }

    @Test
    void shouldGetRestaurant() {
        RestaurantEntity entity = restaurant("r1", "NYC", "UTC");
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(entity));

        RestaurantResponse response = service.getRestaurant("r1");

        assertThat(response.id()).isEqualTo("r1");
        assertThat(response.timezone()).isEqualTo("UTC");
    }

    @Test
    void shouldThrowWhenRestaurantNotFound() {
        when(restaurantRepository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getRestaurant("missing"))
                .isInstanceOf(RestaurantNotFoundException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void shouldListRestaurants() {
        RestaurantEntity entity = restaurant("r1", "NYC", "America/New_York");
        when(restaurantRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity)));

        List<RestaurantResponse> list = service.listRestaurants(org.springframework.data.domain.PageRequest.of(0, 10));

        assertThat(list).hasSize(1);
        assertThat(list.get(0).id()).isEqualTo("r1");
    }

    @Test
    void shouldUpdateRestaurant() {
        RestaurantEntity existing = restaurant("r1", "Old", "UTC");
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(existing));
        when(restaurantRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        RestaurantResponse response = service.updateRestaurant("r1",
                new UpdateRestaurantRequest("New Name", "Europe/London"));

        assertThat(response.name()).isEqualTo("New Name");
        assertThat(response.timezone()).isEqualTo("Europe/London");
    }

    @Test
    void shouldDeleteRestaurant() {
        when(restaurantRepository.existsById("r1")).thenReturn(true);

        service.deleteRestaurant("r1");

        verify(restaurantRepository).deleteById("r1");
    }

    @Test
    void shouldThrowWhenDeletingNonExistentRestaurant() {
        when(restaurantRepository.existsById("missing")).thenReturn(false);

        assertThatThrownBy(() -> service.deleteRestaurant("missing"))
                .isInstanceOf(RestaurantNotFoundException.class);
    }

    private RestaurantEntity restaurant(String id, String name, String timezone) {
        RestaurantEntity r = new RestaurantEntity();
        r.setId(id);
        r.setName(name);
        r.setTimezone(timezone);
        r.setCreatedAt(OffsetDateTime.now());
        r.setUpdatedAt(OffsetDateTime.now());
        return r;
    }
}
