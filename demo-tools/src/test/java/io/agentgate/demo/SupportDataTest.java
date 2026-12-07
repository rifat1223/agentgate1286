package io.agentgate.demo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SupportDataTest {

    @Test
    void seedsFiftyCustomersWithThreeOrdersEach() {
        SupportData data = new SupportData();
        assertThat(data.customer("C1001")).isNotNull();
        assertThat(data.customer("C1050")).isNotNull();
        assertThat(data.ordersOf("C1001")).hasSize(3);
        assertThat(data.order("O5001").customerId()).isEqualTo("C1001");
        assertThat(data.order("O5004").customerId()).isEqualTo("C1002");
    }

    @Test
    void phoneNumbersLookBangladeshi() {
        SupportData data = new SupportData();
        assertThat(data.customer("C1001").phone()).matches("01[3-9][0-9]{8}");
        assertThat(data.customer("C1001").nationalId()).hasSize(17);
    }
}
