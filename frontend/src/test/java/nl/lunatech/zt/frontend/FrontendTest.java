package nl.lunatech.zt.frontend;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.test.autoconfigure.AutoConfigureMockRestServiceServer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"OIDC_CLIENT_SECRET=test-secret",
		"backend.url=http://backend.test" })
@AutoConfigureMockMvc
@AutoConfigureMockRestServiceServer
class FrontendTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	MockRestServiceServer backend;

	@Autowired
	ClientRegistrationRepository registrations;

	/** oidcLogin() also stores an authorized client whose access token value is "access-token". */
	OidcLoginRequestPostProcessor loggedInAs(String user) {
		return oidcLogin()
				.clientRegistration(registrations.findByRegistrationId("keycloak"))
				.idToken(t -> t.claim("preferred_username", user).claim("roles", List.of("reader")));
	}

	@Test
	void anonymousUserIsSentToLogin() throws Exception {
		mvc.perform(get("/"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/oauth2/authorization/keycloak"));
	}

	@Test
	void loginGoesToBrowserFacingKeycloakWithPkce() throws Exception {
		mvc.perform(get("/oauth2/authorization/keycloak"))
				.andExpect(status().is3xxRedirection())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Location", allOf(
						startsWith("https://auth.localtest.me/realms/zt/protocol/openid-connect/auth?"),
						containsString("client_id=notes-web"),
						containsString("code_challenge_method=S256"))));
	}

	@Test
	void pageShowsNotesFetchedWithTheUsersToken() throws Exception {
		backend.expect(requestTo("http://backend.test/api/notes"))
				.andExpect(method(org.springframework.http.HttpMethod.GET))
				.andExpect(header("Authorization", "Bearer access-token"))
				.andRespond(withSuccess("""
						[{"id":1,"author":"alice","body":"hello zero trust","createdAt":"2026-12-16T10:00:00Z"}]""",
						MediaType.APPLICATION_JSON));

		mvc.perform(get("/").with(loggedInAs("bob")))
				.andExpect(status().isOk())
				.andExpect(content().string(allOf(
						containsString("bob"),
						containsString("reader"),
						containsString("hello zero trust"))));
		backend.verify();
	}

	@Test
	void writeRejectedByBackendShowsBanner() throws Exception {
		backend.expect(requestTo("http://backend.test/api/notes"))
				.andExpect(method(org.springframework.http.HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer access-token"))
				.andRespond(withStatus(HttpStatus.FORBIDDEN));

		mvc.perform(post("/notes").param("body", "hi").with(loggedInAs("bob")).with(csrf()))
				.andExpect(redirectedUrl("/"))
				.andExpect(flash().attribute("error", containsString("not allowed to write")));
		backend.verify();
	}
}
