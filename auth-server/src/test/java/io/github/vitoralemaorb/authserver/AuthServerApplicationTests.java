package io.github.vitoralemaorb.authserver;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "AUTH_DEMO_USER_PASSWORD=authpassword",
        "FINANCE_HUB_CLIENT_SECRET=financesecret"
})
class AuthServerApplicationTests {

    @Test
    void contextLoads() {
    }
}
