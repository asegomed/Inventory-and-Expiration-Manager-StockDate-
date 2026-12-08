package stockdate.presentation.dto.response;

// JSON body returned with HTTP 400, 404 and 503 errors: {"message": "..."}.
public record ApiError(String message) {
}
