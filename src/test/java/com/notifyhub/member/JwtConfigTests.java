package com.notifyhub.member;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;

import com.notifyhub.TestJwtSecret;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class JwtConfigTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(JwtConfig.class)
		.withBean(Clock.class, Clock::systemUTC);

	@Test
	void startsWithKeyOf32Bytes() {
		runner.withPropertyValues("notifyhub.jwt.secret=" + TestJwtSecret.random(32))
			.run(context -> assertThat(context).hasSingleBean(JwtDecoder.class));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "not-base64!" })
	void refusesToStartWithoutValidKey(String secret) {
		assertStartupFails(secret);
	}

	@Test
	void refusesToStartWithShortKeyAndDoesNotRevealIt() {
		assertStartupFails(TestJwtSecret.random(31));
	}

	private void assertStartupFails(String secret) {
		runner.withPropertyValues("notifyhub.jwt.secret=" + secret).run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("NOTIFYHUB_JWT_SECRET");
			if (!secret.isBlank()) {
				assertThat(context.getStartupFailure()).hasStackTraceContaining("NOTIFYHUB_JWT_SECRET");
				assertThat(Throwables.getStackTrace(context.getStartupFailure()))
					.doesNotContain(secret);
			}
		});
	}

}
