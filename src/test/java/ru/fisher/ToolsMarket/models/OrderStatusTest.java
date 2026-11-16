package ru.fisher.ToolsMarket.models;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Канон статусов заказа: подписи, порядок шагов и правило «достигнут».
 * От него зависят бейдж статуса и таймлайн во всех шаблонах,
 * поэтому значения проверяются явно.
 */
class OrderStatusTest {

    @Test
    void titlesMatchTheDesign() {
        assertThat(OrderStatus.CREATED.getTitle()).isEqualTo("Создан");
        assertThat(OrderStatus.PROCESSING.getTitle()).isEqualTo("В обработке");
        assertThat(OrderStatus.PAID.getTitle()).isEqualTo("Оплачен");
        assertThat(OrderStatus.COMPLETED.getTitle()).isEqualTo("Завершен");
        assertThat(OrderStatus.CANCELLED.getTitle()).isEqualTo("Отменен");
    }

    @Test
    void pluralTitlesMatchTheDesign() {
        assertThat(OrderStatus.CREATED.getPluralTitle()).isEqualTo("Созданы");
        assertThat(OrderStatus.PROCESSING.getPluralTitle()).isEqualTo("В обработке");
        assertThat(OrderStatus.PAID.getPluralTitle()).isEqualTo("Оплачены");
        assertThat(OrderStatus.COMPLETED.getPluralTitle()).isEqualTo("Завершены");
        assertThat(OrderStatus.CANCELLED.getPluralTitle()).isEqualTo("Отменены");
    }

    @Test
    void cssModifiersAreUniqueAndStable() {
        assertThat(OrderStatus.CREATED.getCssModifier()).isEqualTo("created");
        assertThat(OrderStatus.PROCESSING.getCssModifier()).isEqualTo("processing");
        assertThat(OrderStatus.PAID.getCssModifier()).isEqualTo("paid");
        assertThat(OrderStatus.COMPLETED.getCssModifier()).isEqualTo("completed");
        assertThat(OrderStatus.CANCELLED.getCssModifier()).isEqualTo("cancelled");
    }

    @Test
    void iconsAreSetForEveryStatus() {
        for (OrderStatus status : OrderStatus.values()) {
            assertThat(status.getIcon()).startsWith("bi-");
            assertThat(status.getDescription()).isNotBlank();
        }
    }

    @Test
    void timelineFollowsStateMachineOrder() {
        assertThat(OrderStatus.timeline())
                .containsExactly(OrderStatus.CREATED, OrderStatus.PROCESSING,
                        OrderStatus.PAID, OrderStatus.COMPLETED);
        assertThat(OrderStatus.timeline()).doesNotContain(OrderStatus.CANCELLED);
    }

    @Test
    void stepsAreOrderedAlongTheChain() {
        assertThat(OrderStatus.CREATED.getStep()).isLessThan(OrderStatus.PROCESSING.getStep());
        assertThat(OrderStatus.PROCESSING.getStep()).isLessThan(OrderStatus.PAID.getStep());
        assertThat(OrderStatus.PAID.getStep()).isLessThan(OrderStatus.COMPLETED.getStep());
        assertThat(OrderStatus.CANCELLED.getStep()).isEqualTo(-1);
    }

    @Test
    void reachedStepsFollowTheCurrentStatus() {
        assertThat(OrderStatus.CREATED.isReachedBy(OrderStatus.CREATED)).isTrue();
        assertThat(OrderStatus.PROCESSING.isReachedBy(OrderStatus.CREATED)).isFalse();
        assertThat(OrderStatus.PROCESSING.isReachedBy(OrderStatus.PROCESSING)).isTrue();
        assertThat(OrderStatus.PAID.isReachedBy(OrderStatus.PROCESSING)).isFalse();
        assertThat(OrderStatus.PAID.isReachedBy(OrderStatus.PAID)).isTrue();
        assertThat(OrderStatus.COMPLETED.isReachedBy(OrderStatus.PAID)).isFalse();
        assertThat(OrderStatus.COMPLETED.isReachedBy(OrderStatus.COMPLETED)).isTrue();
    }

    @Test
    void cancelledOrderReachesNoStep() {
        for (OrderStatus step : OrderStatus.timeline()) {
            assertThat(step.isReachedBy(OrderStatus.CANCELLED)).isFalse();
        }
        assertThat(OrderStatus.CANCELLED.isReachedBy(OrderStatus.CANCELLED)).isFalse();
    }

    @Test
    void activeStatusExcludesFinalOnes() {
        assertThat(OrderStatus.CREATED.isActive()).isTrue();
        assertThat(OrderStatus.PROCESSING.isActive()).isTrue();
        assertThat(OrderStatus.PAID.isActive()).isTrue();
        assertThat(OrderStatus.COMPLETED.isActive()).isFalse();
        assertThat(OrderStatus.CANCELLED.isActive()).isFalse();
    }

    @Test
    void unknownStatusFromStorageDoesNotThrow() {
        assertThat(OrderStatus.fromStorage("CREATED")).isEqualTo(OrderStatus.CREATED);
        assertThat(OrderStatus.fromStorage(" completed ")).isEqualTo(OrderStatus.COMPLETED);
        assertThat(OrderStatus.fromStorage("SHIPPED")).isNull();
        assertThat(OrderStatus.fromStorage(null)).isNull();
        assertThat(OrderStatus.fromStorage("  ")).isNull();
    }
}
