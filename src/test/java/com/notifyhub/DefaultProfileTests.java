package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.notifyhub.common.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.mock.env.MockEnvironment;

/**
 * 會員模組完成前，沒有 dev 或 test profile 就沒有 CurrentUserProvider，應用程式無法啟動，
 * 因此只檢查元件掃描的結果。
 */
class DefaultProfileTests {

	private static final String FAKE_PROVIDER = "com.notifyhub.common.FixedCurrentUserProvider";

	@Test
	void fakeUserIsNotLoadedWithoutDevOrTestProfile() {
		assertThat(scanCurrentUserProviders()).isEmpty();
		assertThat(scanCurrentUserProviders("prod")).isEmpty();
	}

	@Test
	void fakeUserIsLoadedInDevAndTestProfiles() {
		assertThat(scanCurrentUserProviders("dev")).containsExactly(FAKE_PROVIDER);
		assertThat(scanCurrentUserProviders("test")).containsExactly(FAKE_PROVIDER);
	}

	private static List<String> scanCurrentUserProviders(String... profiles) {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles(profiles);
		var scanner = new ClassPathScanningCandidateComponentProvider(false, environment);
		scanner.addIncludeFilter(new AssignableTypeFilter(CurrentUserProvider.class));
		return scanner.findCandidateComponents("com.notifyhub")
			.stream()
			.map(definition -> definition.getBeanClassName())
			.toList();
	}

}
