package pet.project.web.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import pet.project.auth.dto.UserCreateDto;

import java.util.Map;

@Component
public class AuthServiceClient {
    private final RestClient client;

    public AuthServiceClient(RestClient.Builder builder,
                             @Value("${auth-service.url:http://localhost:9000}") String baseUrl) {
        this.client = builder.baseUrl(baseUrl).build();
    }

    public AuthApiResult register(UserCreateDto dto) {
        Map<String, Object> body = Map.of(
                "firstname", dto.getFirstname(),
                "lastname", dto.getLastname(),
                "username", dto.getUsername(),
                "email", dto.getEmail(),
                "password", dto.getPassword());
        return post("/api/auth/register", body);
    }

    public AuthApiResult forgotPassword(String identifier) {
        return post("/api/auth/password/forgot", Map.of("identifier", identifier));
    }

    public AuthApiResult resetPassword(String token, String password) {
        return post("/api/auth/password/reset", Map.of("token", token, "password", password));
    }

    private AuthApiResult post(String uri, Object body) {
        try {
            var response = client.post().uri(uri).contentType(MediaType.APPLICATION_JSON)
                    .body(body).retrieve().toEntity(String.class);
            return new AuthApiResult(response.getStatusCode().value(), response.getBody());
        } catch (RestClientResponseException e) {
            return new AuthApiResult(e.getStatusCode().value(), e.getResponseBodyAsString());
        } catch (RuntimeException e) {
            return new AuthApiResult(503, "Сервис авторизации временно недоступен");
        }
    }
}
