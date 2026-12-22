package io.github.vitoralemaorb.authserver.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

// Só no perfil dev: fora dele, não existe credencial padrão.
@Profile("dev")
@Component
public class DemoUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserInitializer.class);

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;
    private final String cpf;

    public DemoUserInitializer(AppUserRepository appUserRepository,
                               PasswordEncoder passwordEncoder,
                               @Value("${auth.demo-user.username}") String username,
                               @Value("${auth.demo-user.password}") String password,
                               @Value("${auth.demo-user.cpf}") String cpf) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.password = password;
        this.cpf = cpf;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (appUserRepository.findByUsername(username).isPresent()) {
            return;
        }

        appUserRepository.save(new AppUser(username, passwordEncoder.encode(password), cpf));
        log.info("Usuário de demonstração criado: {}", username);
    }

}
