package com.nordinary.hush.packs

import com.google.gson.Gson
import com.nordinary.hush.models.SoundGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PackManifestTest {

  private val gson = Gson()

  @Test
  fun parse_readsAValidManifest() {
    val pack = PackManifest.parse(PackFixtures.manifest(), gson)
    assertEquals("test", pack.id)
    assertEquals(listOf("tone", "drops"), pack.sounds.map { it.key })
    val sound = pack.sounds.first()
    assertEquals(SoundGroup.NATURE, sound.group)
    assertEquals(PackClip("tone-bed.opus", 96000), sound.bed?.clip)
    assertEquals(4800, sound.bed?.crossfadeFrames)
    assertEquals(0.5F, sound.layers.single().params.maxPan)
    assertEquals(listOf("tone-bed.opus", "tone-layer.opus"), sound.clips.map { it.file })
  }

  @Test
  fun parse_rejectsInvalidManifests() {
    val valid = PackFixtures.manifest()
    listOf(
      valid.replace("\"format\": 1", "\"format\": 2"),
      valid.replace("\"id\": \"test\"", "\"id\": \"Test\""),
      valid.replace("\"group\": \"NATURE\"", "\"group\": \"USER\""),
      valid.replace("tone-bed.opus", "../tone-bed.opus"),
      valid.replace("tone-bed.opus", "sub/tone-bed.opus"),
      valid.replace("\"frames\": 96000", "\"frames\": 2000000000"),
      valid.replace("\"crossfadeFrames\": 4800", "\"crossfadeFrames\": 48001"),
      valid.replace("\"minGap\": 2", "\"minGap\": 9"),
      valid.replace("https://example.com/tone", "http://example.com/tone"),
      PackFixtures.manifest(keys = listOf("tone", "tone")),
      "{not json",
    ).forEach { manifest ->
      assertThrows(manifest, InvalidPackException::class.java) { PackManifest.parse(manifest, gson) }
    }
  }

  @Test
  fun parse_limitsOverlappingClips() {
    val manifest = PackFixtures.manifest().replace("\"minGap\": 2", "\"maxOverlap\": 2000000000, \"minGap\": 2")
    assertEquals(32, PackManifest.parse(manifest, gson).sounds.first().layers.single().params.maxOverlap)
  }

  @Test
  fun parse_readsTranslations() {
    val manifest = PackFixtures.manifest()
      .replace("\"name\": \"Test pack test\"", "\"name\": \"Test pack test\", $GERMAN_PACK")
      .replace("\"key\": \"tone\",", "\"key\": \"tone\", $GERMAN_SOUND")
    val pack = PackManifest.parse(manifest, gson)
    assertEquals(mapOf("de" to PackTexts("Testpaket", "Töne.")), pack.translations)
    assertEquals(mapOf("de" to PackTexts("Ton", "Ein Testklang.")), pack.sounds.first().translations)
    assertEquals(emptyMap<String, PackTexts>(), pack.sounds.last().translations)
  }

  @Test
  fun parse_rejectsInvalidTranslations() {
    listOf(
      """"translations": {"DE": {"name": "Testpaket", "description": "Töne."}}""",
      """"translations": {"de": {"name": "Testpaket"}}""",
      """"translations": {"de": null}""",
    ).forEach { translations ->
      val manifest = PackFixtures.manifest().replace(
        "\"name\": \"Test pack test\"",
        "\"name\": \"Test pack test\", $translations",
      )
      assertThrows(manifest, InvalidPackException::class.java) { PackManifest.parse(manifest, gson) }
    }
  }

  @Test
  fun parse_requiresCredits() {
    val manifest = PackFixtures.manifest().replace(Regex("\"credits\": \\[[^]]*]"), "\"credits\": []")
    assertThrows(InvalidPackException::class.java) { PackManifest.parse(manifest, gson) }
  }

  private companion object {
    const val GERMAN_PACK = """"translations": {"de": {"name": "Testpaket", "description": "Töne."}}"""
    const val GERMAN_SOUND = """"translations": {"de": {"name": "Ton", "description": "Ein Testklang."}},"""
  }
}
