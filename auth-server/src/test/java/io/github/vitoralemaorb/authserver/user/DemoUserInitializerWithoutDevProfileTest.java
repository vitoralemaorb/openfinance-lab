package io.github.vitoralemaorb.authserver.user;

import io.github.vitoralemaorb.authserver.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

// Mesmas anotações do AuthServerApplicationTests: o Spring reaproveita o contexto e o container.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"FINANCE_HUB_CLIENT_SECRET=financesecret", "BANCO_ORION_CLIENT_SECRET=orionsecret"})
class DemoUserInitializerWithoutDevProfileTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AppUserRepository appUserRepository;

    @Test
    @DisplayName("Sem o perfil dev, não cria a usuária de demonstração")
    void doesNotCreateTheDemoUserWithoutTheDevProfile() {
        assertThat(context.getBeansOfType(DemoUserInitializer.class)).isEmpty();
        assertThat(appUserRepository.findByUsername("ana")).isEmpty();
    }
}
