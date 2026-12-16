package nl.lunatech.zt.backend;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the real security chain, role mapping (application.yaml) and SQL against H2.
 * Only JWT signature checking is replaced: the bearer token value is the username.
 */
@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:notes",
		"spring.datasource.username=sa",
		"spring.datasource.password=" })
@AutoConfigureMockMvc
class NotesApiTest {

	static final Map<String, List<String>> ROLES = Map.of(
			"alice", List.of("reader", "writer"),
			"bob", List.of("reader"));

	@TestConfiguration
	static class FakeKeycloak {
		@Bean
		JwtDecoder jwtDecoder() {
			return token -> Jwt.withTokenValue(token)
					.header("alg", "none")
					.claim("preferred_username", token)
					.claim("roles", ROLES.getOrDefault(token, List.of()))
					.build();
		}
	}

	@Autowired
	MockMvc mvc;

	@Test
	void listWithoutTokenIsUnauthorized() throws Exception {
		mvc.perform(get("/api/notes")).andExpect(status().isUnauthorized());
	}

	@Test
	void readerCanList() throws Exception {
		mvc.perform(get("/api/notes").header("Authorization", "Bearer bob"))
				.andExpect(status().isOk());
	}

	@Test
	void userWithoutRoleCannotList() throws Exception {
		mvc.perform(get("/api/notes").header("Authorization", "Bearer mallory"))
				.andExpect(status().isForbidden());
	}

	@Test
	void readerCannotCreate() throws Exception {
		mvc.perform(post("/api/notes").header("Authorization", "Bearer bob")
				.contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void writerCreatesNoteWithAuthorFromTokenNotFromBody() throws Exception {
		mvc.perform(post("/api/notes").header("Authorization", "Bearer alice")
				.contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\",\"author\":\"mallory\"}"))
				.andExpect(status().isCreated())
				.andExpect(content().string(""));
		mvc.perform(get("/api/notes").header("Authorization", "Bearer bob"))
				.andExpect(jsonPath("$[0].author").value("alice"))
				.andExpect(jsonPath("$[0].body").value("hi"))
				.andExpect(jsonPath("$[0].id").isNumber())
				.andExpect(jsonPath("$[0].createdAt").isString());
	}

	@Test
	void blankBodyIsRejected() throws Exception {
		mvc.perform(post("/api/notes").header("Authorization", "Bearer alice")
				.contentType(MediaType.APPLICATION_JSON).content("{\"body\":\" \"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void tooLongBodyIsRejected() throws Exception {
		mvc.perform(post("/api/notes").header("Authorization", "Bearer alice")
				.contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + "x".repeat(501) + "\"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void unknownEndpointIsDeniedEvenWithValidToken() throws Exception {
		mvc.perform(get("/api/admin").header("Authorization", "Bearer alice"))
				.andExpect(status().isForbidden());
	}
}
