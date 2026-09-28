import { ApiError, isFetchFailure } from "./errors";

export type FetchResult<T> = { data?: T; error?: unknown; response: Response };

/**
 * `data` of an openapi-fetch call, or an {@link ApiError}: from the response for a non-2xx, or a
 * `network` error when no answer came. Shared by the browser and the server client.
 */
export async function dataOrThrow<T>(promise: Promise<FetchResult<T>>): Promise<T> {
  let result: FetchResult<T>;
  try {
    result = await promise;
  } catch (cause) {
    // Our server client already turned its fetch failures into ApiErrors; everything that is not a
    // fetch failure (an ApiError, a Next.js signal, a bug) goes on unchanged.
    throw isFetchFailure(cause) ? ApiError.network(cause) : cause;
  }
  if (!result.response.ok) throw ApiError.fromResponse(result.response, result.error);
  return result.data as T;
}
