package nl.lunatech.zt.backend;

import java.time.OffsetDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notes")
class NotesController {

	record Note(long id, String author, String body, OffsetDateTime createdAt) {}

	record NewNote(@NotBlank @Size(max = 500) String body) {}

	private final JdbcClient db;

	NotesController(JdbcClient db) {
		this.db = db;
	}

	@GetMapping
	List<Note> list() {
		return db.sql("select id, author, body, created_at from notes order by id desc").query(Note.class).list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	void create(@Valid @RequestBody NewNote note, @AuthenticationPrincipal Jwt jwt) {
		// Author comes from the verified token, never from the request body.
		db.sql("insert into notes (author, body) values (?, ?)")
				.params(jwt.getClaimAsString("preferred_username"), note.body())
				.update();
	}
}
