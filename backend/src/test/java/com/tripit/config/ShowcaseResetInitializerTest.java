package com.tripit.config;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ShowcaseResetInitializerTest {
    @Test
    void normalProductionAndLocalProfilesCannotRunReset() {
        for (String profile : new String[]{"prod", "mysql", "showcase-reset"}) {
            DataSource dataSource = mock(DataSource.class);
            new ApplicationContextRunner()
                    .withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                    .withBean(DataSource.class, () -> dataSource)
                    .withUserConfiguration(ShowcaseResetInitializer.class)
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).doesNotHaveBean(ShowcaseResetInitializer.class);
                        verifyNoInteractions(dataSource);
                    });
        }
    }
}
