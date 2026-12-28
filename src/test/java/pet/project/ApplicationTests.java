package pet.project;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.session.SessionRepository;
import org.springframework.session.data.redis.RedisSessionRepository;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

@SpringBootTest(properties = {
		"spring.storage.type=local",
		"spring.storage.local_drive.path=build/test-storage/"
})
class ApplicationTests {
	@Autowired
	private SessionRepository<?> sessionRepository;

	@Test
	void contextLoads() {
		assertInstanceOf(RedisSessionRepository.class, sessionRepository);
	}

}
