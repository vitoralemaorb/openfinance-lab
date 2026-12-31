package io.github.vitoralemaorb.authserver;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"FINANCE_HUB_CLIENT_SECRET=financesecret", "BANCO_ORION_CLIENT_SECRET=orionsecret"})
class AuthServerApplicationTests {

    @Test
    void contextLoads() {
    }
}
