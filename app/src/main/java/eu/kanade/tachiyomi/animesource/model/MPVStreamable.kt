package eu.kanade.tachiyomi.animesource.model

/**
 * Host stub for the Yuzono/Aniyomi lib marker for videos that can be handed to
 * an MPV player. AniSync Plus plays through Media3 and never calls MPV-specific
 * members; the type only needs to exist so extension classes that implement or
 * reference it link against the host copy (PARENT_PACKAGES delegates
 * `eu.kanade.tachiyomi.animesource.` to the host classloader).
 *
 * NOTE: upstream member set could not be verified from here, so this is a
 * marker interface. If a source's MPV handoff is ever wired up, mirror the
 * real members then.
 */
interface MPVStreamable
