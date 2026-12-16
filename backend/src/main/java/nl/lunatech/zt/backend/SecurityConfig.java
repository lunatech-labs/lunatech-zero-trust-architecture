package nl.lunatech.zt.backend;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Configuration
class SecurityConfig {

	@Bean
	SecurityFilterChain api(HttpSecurity http) throws Exception {
		return http
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/actuator/health/**", "/error").permitAll()
						.requestMatchers(GET, "/api/notes").hasAnyRole("reader", "writer")
						.requestMatchers(POST, "/api/notes").hasRole("writer")
						.anyRequest().denyAll())
				.oauth2ResourceServer(rs -> rs.jwt(Customizer.withDefaults()))
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				// Stateless bearer-token API: no cookies, so no CSRF surface.
				.csrf(csrf -> csrf.disable())
				.build();
	}
}
