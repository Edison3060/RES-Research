package io.muzoo.ssc.research;

import io.muzoo.ssc.research.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(PostgresTestConfig.class)
class ResearchApplicationTests {

    @Test
    void contextLoads() {
    }
}
