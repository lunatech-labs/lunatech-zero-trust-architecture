package nl.lunatech.zt.frontend;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class NotesController {

	record Note(long id, String author, String body, String createdAt) {}

	private final RestClient backend;

	NotesController(RestClient.Builder builder, @Value("${backend.url}") String backendUrl) {
		this.backend = builder.baseUrl(backendUrl).build();
	}

	@GetMapping("/")
	String index(Model model, @AuthenticationPrincipal OidcUser user,
			@RegisteredOAuth2AuthorizedClient("keycloak") OAuth2AuthorizedClient client) {
		model.addAttribute("user", user.getPreferredUsername());
		model.addAttribute("roles", user.getClaimAsStringList("roles"));
		try {
			// The user's own access token is relayed: the backend decides, not the frontend.
			model.addAttribute("notes", backend.get().uri("/api/notes")
					.headers(h -> h.setBearerAuth(client.getAccessToken().getTokenValue()))
					.retrieve()
					.body(new ParameterizedTypeReference<List<Note>>() {}));
		}
		catch (HttpClientErrorException e) {
			model.addAttribute("notes", List.of());
			model.addAttribute("error", "Backend refused: " + e.getStatusCode());
		}
		return "index";
	}

	@PostMapping("/notes")
	String add(@RequestParam String body,
			@RegisteredOAuth2AuthorizedClient("keycloak") OAuth2AuthorizedClient client, RedirectAttributes redirect) {
		try {
			backend.post().uri("/api/notes")
					.headers(h -> h.setBearerAuth(client.getAccessToken().getTokenValue()))
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("body", body))
					.retrieve()
					.toBodilessEntity();
		}
		catch (HttpClientErrorException.Forbidden e) {
			redirect.addFlashAttribute("error", "You are not allowed to write notes (403 from backend).");
		}
		catch (HttpClientErrorException e) {
			redirect.addFlashAttribute("error", "Backend refused: " + e.getStatusCode());
		}
		return "redirect:/";
	}
}
