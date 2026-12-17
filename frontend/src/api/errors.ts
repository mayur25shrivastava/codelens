export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public requestId?: string,
    /** Seconds from the Retry-After header on 429 answers. */
    public retryAfter?: number,
  ) {
    super(message)
  }
}

/** Builds an ApiError from a failed Response (the body is the server's standard error JSON when there is one). */
export async function errorFrom(res: Response): Promise<ApiError> {
  let err: { code?: string; message?: string; requestId?: string } = {}
  try {
    err = await res.json()
  } catch {
    /* non-JSON error body */
  }
  const retry = Number(res.headers?.get?.('Retry-After'))
  return new ApiError(
    res.status,
    err.code ?? 'HTTP_ERROR',
    err.message ?? res.statusText,
    err.requestId,
    Number.isFinite(retry) && retry > 0 ? retry : undefined,
  )
}
