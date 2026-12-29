package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;

import com.notifyhub.common.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestDatabaseConfiguration.class)
class DefaultProfileTests {

	@Autowired
	private ObjectProvider<CurrentUserProvider> currentUserProvider;

	@Test
	void fakeUserIsNotLoadedWithoutDevOrTestProfile() {
		assertThat(currentUserProvider.stream()).isEmpty();
	}

}
