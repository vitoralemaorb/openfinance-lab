package io.github.vitoralemaorb.authserver.user;

import io.github.vitoralemaorb.authserver.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(
        properties = {
                "AUTH_DEMO_USER_PASSWORD=authpassword",
                "FINANCE_HUB_CLIENT_SECRET=financesecret",
                "BANCO_ORION_CLIENT_SECRET=orionsecret"
        })
class DemoUserInitializerTest {

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DemoUserInitializer demoUserInitializer;

    @Test
    @DisplayName("Cria o usuário de demonstração com a senha em BCrypt e o CPF")
    void createsTheDemoUserWithABcryptHash() {
        AppUser ana = appUserRepository.findByUsername("ana").orElseThrow();

        assertThat(ana.getPasswordHash()).startsWith("{bcrypt}");
        assertThat(passwordEncoder.matches("authpassword", ana.getPasswordHash())).isTrue();
        assertThat(ana.isEnabled()).isTrue();
        assertThat(ana.getCpf()).isEqualTo("52998224725");
    }

    @Test
    @DisplayName("Não duplica o usuário de demonstração ao rodar de novo")
    void doesNotDuplicateTheDemoUser() {
        demoUserInitializer.run(new DefaultApplicationArguments());

        assertThat(appUserRepository.count()).isEqualTo(1);
    }
}
