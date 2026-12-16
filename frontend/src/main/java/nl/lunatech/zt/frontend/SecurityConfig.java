package nl.lunatech.zt.frontend;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {

	@Bean
	SecurityFilterChain web(HttpSecurity http, @Value("${logout.url}") String keycloakLogoutUrl) throws Exception {
		return http
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/actuator/health/**", "/error").permitAll()
						.anyRequest().authenticated())
				// Authorization code flow; Spring Security 7 adds PKCE for confidential clients too.
				.oauth2Login(Customizer.withDefaults())
				// End the local session, then the Keycloak SSO session.
				.logout(logout -> logout.logoutSuccessUrl(keycloakLogoutUrl))
				.build();
	}
}
