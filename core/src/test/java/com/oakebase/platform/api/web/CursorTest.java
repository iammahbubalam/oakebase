package com.oakebase.platform.api.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("cursor pagination")
class CursorTest {

    @Test
    @DisplayName("a cursor round-trips its keys and is url-safe")
    void roundTrip() {
        UUID id = UUID.randomUUID();
        String cursor = Cursor.encode("products", "MILK-1L", id);

        assertThat(cursor).matches("[A-Za-z0-9_-]+");
        assertThat(Cursor.decode(cursor, "products", 2)).containsExactly("MILK-1L", id.toString());
    }

    @Test
    @DisplayName("no cursor means the first page")
    void blankIsFirstPage() {
        assertThat(Cursor.decode(null, "products", 2)).isNull();
        assertThat(Cursor.decode(" ", "products", 2)).isNull();
    }

    @Test
    @DisplayName("a cursor issued by another list, with the wrong key count, or not base64 is INVALID_CURSOR")
    void refusesForeignOrMalformed() {
        String categories = Cursor.encode("categories", "DAIRY", UUID.randomUUID());

        for (String bad : List.of(categories, Cursor.encode("products", "ONLY-ONE-KEY"), "!!not-base64!!")) {
            assertThatThrownBy(() -> Cursor.decode(bad, "products", 2))
                    .isInstanceOfSatisfying(DomainException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonError.INVALID_CURSOR));
        }
    }

    @Test
    @DisplayName("a key its parser refuses is INVALID_CURSOR, not a 500")
    void refusesUnparseableKey() {
        assertThatThrownBy(() -> Cursor.uuid("not-a-uuid"))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonError.INVALID_CURSOR));
        assertThatThrownBy(() -> Cursor.key("x", s -> { throw new IllegalArgumentException(); }))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonError.INVALID_CURSOR));
    }

    @Test
    @DisplayName("limit defaults to 50 and is capped at 200")
    void limitRule() {
        assertThat(Cursor.limit(0)).isEqualTo(50);
        assertThat(Cursor.limit(-3)).isEqualTo(50);
        assertThat(Cursor.limit(10)).isEqualTo(10);
        assertThat(Cursor.limit(5000)).isEqualTo(200);
    }

    @Test
    @DisplayName("a page built from limit+1 rows drops the extra and points at the last kept row")
    void pageOf() {
        CursorPage<String> full = CursorPage.of(List.of("a", "b", "c"), 2, String::toUpperCase, s -> "after-" + s);
        assertThat(full.items()).containsExactly("A", "B");
        assertThat(full.nextCursor()).isEqualTo("after-b");

        CursorPage<String> last = CursorPage.of(List.of("a", "b"), 2, String::toUpperCase, s -> "after-" + s);
        assertThat(last.items()).containsExactly("A", "B");
        assertThat(last.nextCursor()).isNull();
    }
}
