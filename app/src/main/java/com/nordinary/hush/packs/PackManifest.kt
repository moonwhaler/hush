package com.nordinary.hush.packs

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.nordinary.hush.engine.source.recorded.CLIP_SAMPLE_RATE
import com.nordinary.hush.engine.source.recorded.LayerParams
import com.nordinary.hush.models.Credit
import com.nordinary.hush.models.SoundGroup

/**
 * Reads and validates `manifest.json`, format version [FORMAT].
 */
object PackManifest {

  const val FILE_NAME = "manifest.json"
  const val FORMAT = 1

  val ID_PATTERN = Regex("[a-z][a-z0-9_]{0,39}")
  private val LANGUAGE_PATTERN = Regex("[a-z]{2,3}")
  val CLIP_FILE_PATTERN = Regex("[A-Za-z0-9_-]{1,64}\\.opus")

  private const val MAX_SOUNDS = 200
  private const val MAX_TEXT = 300
  private const val MAX_OVERLAP = 32
  private const val MAX_FRAMES = 10 * 60 * CLIP_SAMPLE_RATE

  /**
   * @throws InvalidPackException if [json] is not a valid manifest.
   */
  fun parse(json: String, gson: Gson): SoundPack {
    val manifest = try {
      gson.fromJson(json, ManifestJson::class.java)
    } catch (e: JsonParseException) {
      throw InvalidPackException("manifest is not valid JSON: ${e.message}")
    } ?: throw InvalidPackException("manifest is empty")

    ensure(manifest.format == FORMAT) { "unsupported format ${manifest.format}" }
    val id = manifest.id?.takeIf { ID_PATTERN.matches(it) } ?: fail("invalid pack id ${manifest.id}")
    val version = manifest.version?.takeIf { it >= 1 } ?: fail("invalid version ${manifest.version}")
    val sounds = manifest.sounds.orEmpty()
    ensure(sounds.size in 1..MAX_SOUNDS) { "a pack needs 1 to $MAX_SOUNDS sounds" }
    val parsed = sounds.map(::sound)
    ensure(parsed.map { it.key }.toSet().size == parsed.size) { "duplicate sound keys" }
    return SoundPack(
      id = id,
      version = version,
      name = text(manifest.name, "name"),
      description = text(manifest.description, "description"),
      author = text(manifest.author, "author"),
      homepage = manifest.homepage?.also { checkHttps(it, "homepage") },
      sounds = parsed,
      translations = translations(manifest.translations, "pack"),
    )
  }

  /**
   * @throws InvalidPackException if a language code, name or description in [json] is invalid.
   */
  internal fun translations(json: Map<String, TextsJson?>?, field: String): Map<String, PackTexts> {
    return json.orEmpty().mapValues { (language, texts) ->
      ensure(LANGUAGE_PATTERN.matches(language)) { "$field: invalid language $language" }
      PackTexts(text(texts?.name, "$field: $language name"), text(texts?.description, "$field: $language description"))
    }
  }

  private fun sound(json: SoundJson): PackSound {
    val key = json.key?.takeIf { ID_PATTERN.matches(it) } ?: fail("invalid sound key ${json.key}")
    val group = SoundGroup.entries.firstOrNull { it.name == json.group && it != SoundGroup.USER }
      ?: fail("$key: invalid group ${json.group}")

    val credits = json.credits.orEmpty().map { credit(key, it) }
    ensure(credits.isNotEmpty()) { "$key: credits missing" }
    val bed = json.bed?.let { bed ->
      val clip = clip(key, bed.file, bed.frames)
      val crossfade = bed.crossfadeFrames ?: fail("$key: crossfadeFrames missing")
      ensure(crossfade in 0 until clip.frames) { "$key: invalid crossfadeFrames" }
      PackBed(clip, crossfade)
    }

    val layers = json.layers.orEmpty().map { layer(key, it) }
    ensure(bed != null || layers.isNotEmpty()) { "$key: needs a bed or layers" }
    return PackSound(
      key = key,
      name = text(json.name, "$key: name"),
      description = text(json.description, "$key: description"),
      group = group,
      icon = json.icon,
      credits = credits,
      bed = bed,
      layers = layers,
      translations = translations(json.translations, key),
    )
  }

  private fun layer(key: String, json: LayerJson): PackLayer {
    val clips = json.clips.orEmpty().map { clip(key, it.file, it.frames) }
    ensure(clips.isNotEmpty()) { "$key: layer without clips" }
    val params = try {
      LayerParams(
        minGapSeconds = json.minGap ?: fail("$key: minGap missing"),
        maxGapSeconds = json.maxGap ?: fail("$key: maxGap missing"),
        minGainDb = json.minGainDb ?: 0F,
        maxGainDb = json.maxGainDb ?: 0F,
        maxPan = json.maxPan ?: DEFAULT_MAX_PAN,
        maxOverlap = (json.maxOverlap ?: DEFAULT_MAX_OVERLAP).coerceAtMost(MAX_OVERLAP),
      )
    } catch (e: IllegalArgumentException) {
      fail("$key: ${e.message}")
    }

    return PackLayer(params, clips)
  }

  private fun clip(key: String, file: String?, frames: Int?): PackClip {
    if (file == null || !CLIP_FILE_PATTERN.matches(file)) fail("$key: invalid clip file $file")
    if (frames == null || frames !in 1..MAX_FRAMES) fail("$key: invalid frames for $file")
    return PackClip(file, frames)
  }

  private fun credit(key: String, json: CreditJson): Credit {
    val credit = Credit(
      title = text(json.title, "$key: credit title"),
      author = text(json.author, "$key: credit author"),
      license = text(json.license, "$key: credit license"),
      licenseUrl = text(json.licenseUrl, "$key: credit licenseUrl"),
      url = text(json.url, "$key: credit url"),
    )

    checkHttps(credit.licenseUrl, "$key: licenseUrl")
    checkHttps(credit.url, "$key: url")
    return credit
  }

  private fun text(value: String?, field: String): String {
    return value?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TEXT } ?: fail("invalid $field")
  }

  private fun checkHttps(url: String, field: String) = ensure(url.startsWith("https://")) { "$field must be HTTPS" }

  private inline fun ensure(condition: Boolean, message: () -> String) {
    if (!condition) fail(message())
  }

  private fun fail(message: String): Nothing = throw InvalidPackException(message)

  private const val DEFAULT_MAX_PAN = 0.5F
  private const val DEFAULT_MAX_OVERLAP = 2

  private class ManifestJson(
    val format: Int?,
    val id: String?,
    val version: Int?,
    val name: String?,
    val description: String?,
    val author: String?,
    val homepage: String?,
    val sounds: List<SoundJson>?,
    val translations: Map<String, TextsJson?>?,
  )

  private class SoundJson(
    val key: String?,
    val name: String?,
    val description: String?,
    val group: String?,
    val icon: String?,
    val credits: List<CreditJson>?,
    val bed: BedJson?,
    val layers: List<LayerJson>?,
    val translations: Map<String, TextsJson?>?,
  )

  internal class TextsJson(val name: String?, val description: String?)

  private class CreditJson(
    val title: String?,
    val author: String?,
    val license: String?,
    val licenseUrl: String?,
    val url: String?,
  )

  private class BedJson(val file: String?, val frames: Int?, val crossfadeFrames: Int?)

  private class LayerJson(
    val minGap: Float?,
    val maxGap: Float?,
    val minGainDb: Float?,
    val maxGainDb: Float?,
    val maxPan: Float?,
    val maxOverlap: Int?,
    val clips: List<ClipJson>?,
  )

  private class ClipJson(val file: String?, val frames: Int?)
}
