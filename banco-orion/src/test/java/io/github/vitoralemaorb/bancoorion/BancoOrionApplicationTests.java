package io.github.vitoralemaorb.bancoorion;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
// Um valor de teste: o segredo não pode vir do .env de quem roda.
@SpringBootTest(properties = "BANCO_ORION_CLIENT_SECRET=orionsecret")
class BancoOrionApplicationTests {

	@Test
	void contextLoads() {
	}

}
