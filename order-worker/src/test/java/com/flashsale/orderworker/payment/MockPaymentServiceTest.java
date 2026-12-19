package com.flashsale.orderworker.payment;

import org.junit.jupiter.api.Test;

import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class MockPaymentServiceTest {

	private static long declines(MockPaymentService service, int orders) {
		return LongStream.range(1_000_000, 1_000_000 + orders)
				.filter(id -> !service.charge(id, "user", 1)).count();
	}

	@Test
	void declinesAboutTenPercent() {
		long declined = declines(new MockPaymentService(0.1), 20_000);
		assertThat(declined).isBetween(1_700L, 2_300L); // 10% ± 1.5%
	}

	@Test
	void sameOrderAlwaysGetsTheSameAnswer() {
		MockPaymentService service = new MockPaymentService(0.5);
		for (long id = 1; id <= 200; id++) {
			boolean first = service.charge(id, "user", 1);
			for (int i = 0; i < 5; i++) {
				assertThat(service.charge(id, "user", 1)).isEqualTo(first);
			}
		}
	}

	@Test
	void ratesZeroAndOneAreExact() {
		assertThat(declines(new MockPaymentService(0.0), 1_000)).isZero();
		assertThat(declines(new MockPaymentService(1.0), 1_000)).isEqualTo(1_000);
	}
}
