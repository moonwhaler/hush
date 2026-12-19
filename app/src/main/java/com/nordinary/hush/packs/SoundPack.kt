package com.nordinary.hush.packs

import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.engine.source.recorded.LayerParams
import com.nordinary.hush.models.Credit
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.Text
import java.io.Serializable

/**
 * A validated sound pack manifest. Clip files are names of entries in the pack.
 */
data class SoundPack(
  val id: String,
  val version: Int,
  override val name: String,
  override val description: String,
  val author: String,
  val homepage: String?,
  val sounds: List<PackSound>,
  override val translations: Map<String, PackTexts> = emptyMap(),
) : Described {
  val soundIds: Set<String> get() = sounds.mapTo(HashSet()) { soundId(id, it.key) }

  companion object {
    fun soundId(packId: String, key: String) = "${SoundLibrary.PACK_ID_PREFIX}$packId.$key"
  }
}

data class PackSound(
  val key: String,
  override val name: String,
  override val description: String,
  val group: SoundGroup,
  val icon: String?,
  val credits: List<Credit>,
  val bed: PackBed?,
  val layers: List<PackLayer>,
  override val translations: Map<String, PackTexts> = emptyMap(),
) : Described {
  val clips: List<PackClip> get() = listOfNotNull(bed?.clip) + layers.flatMap { it.clips }
}

/**
 * A name and a description in one language.
 */
data class PackTexts(val name: String, val description: String)

/**
 * Something with a [name] and a [description] in English and their [translations], keyed by ISO 639 language code.
 */
interface Described {
  val name: String
  val description: String
  val translations: Map<String, PackTexts>
}

val Described.nameText: Text get() = translated(name, PackTexts::name)

val Described.descriptionText: Text get() = translated(description, PackTexts::description)

private fun Described.translated(value: String, pick: (PackTexts) -> String) =
  Text.Translated(value, translations.mapValues { pick(it.value) })

data class PackClip(val file: String, val frames: Int)

data class PackBed(val clip: PackClip, val crossfadeFrames: Int)

data class PackLayer(val params: LayerParams, val clips: List<PackClip>)

/**
 * Where an installed pack came from: the built-in index, or the release asset [assetId] of the
 * GitHub repository at [repoUrl].
 */
data class PackSource(val repoUrl: String?, val assetId: Long?) : Serializable {
  companion object {
    val INDEX = PackSource(null, null)
  }
}

class InvalidPackException(message: String) : Exception(message)
