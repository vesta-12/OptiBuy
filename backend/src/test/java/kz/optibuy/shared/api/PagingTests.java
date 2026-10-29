package kz.optibuy.shared.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

class PagingTests {

    private static final Map<String, String> SORTABLE = Map.of("name", "organization.name", "joinedAt", "createdAt");
    private static final Sort DEFAULT = Sort.by("createdAt");

    @Test
    void pageResponseCopiesThePageMetadata() {
        PageImpl<String> page = new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 5);

        PageResponse<String> response = PageResponse.from(page);

        assertThat(response).isEqualTo(new PageResponse<>(List.of("a", "b"), 1, 2, 5, 3));
    }

    @Test
    void pageResponseCanMapItems() {
        PageImpl<Integer> page = new PageImpl<>(List.of(1, 2), PageRequest.of(0, 10), 2);

        PageResponse<String> response = PageResponse.from(page, number -> "#" + number);

        assertThat(response.items()).containsExactly("#1", "#2");
        assertThat(response.totalElements()).isEqualTo(2);
        assertThat(response.totalPages()).isEqualTo(1);
    }

    @Test
    void requestedSortIsTranslatedAndGetsAStableTieBreaker() {
        Pageable requested = PageRequest.of(2, 15, Sort.by(Sort.Order.desc("name"), Sort.Order.asc("joinedAt")));

        Pageable restricted = PageRequests.restrictSort(requested, SORTABLE, DEFAULT);

        assertThat(restricted.getPageNumber()).isEqualTo(2);
        assertThat(restricted.getPageSize()).isEqualTo(15);
        assertThat(restricted.getSort()).containsExactly(
                Sort.Order.desc("organization.name"), Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
    }

    @Test
    void defaultSortIsUsedWhenNothingWasRequested() {
        Pageable restricted = PageRequests.restrictSort(PageRequest.of(0, 20), SORTABLE, DEFAULT);

        assertThat(restricted.getSort()).containsExactly(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
    }

    @Test
    void sortByAnythingElseIsRefused() {
        Pageable requested = PageRequest.of(0, 20, Sort.by("passwordHash"));

        assertThatThrownBy(() -> PageRequests.restrictSort(requested, SORTABLE, DEFAULT))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(error.getCode()).isEqualTo("INVALID_SORT");
                    assertThat(error.getMessage()).contains("passwordHash").contains("joinedAt, name");
                });
    }

    @Test
    void entityPathsCannotBeUsedDirectly() {
        Pageable requested = PageRequest.of(0, 20, Sort.by("organization.name"));

        assertThatThrownBy(() -> PageRequests.restrictSort(requested, SORTABLE, DEFAULT))
                .isInstanceOf(ApiException.class);
    }
}
