Put the metrics password here, without a trailing newline, in a file named `metrics_password`:

    printf '%s' "$CODELENS_METRICS_PASSWORD" > infra/observability/secrets/metrics_password

This folder is git-ignored except for this note.
