package com.nordinary.hush.engine

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.nordinary.hush.R
import com.nordinary.hush.engine.source.BlueNoise
import com.nordinary.hush.engine.source.BrownNoise
import com.nordinary.hush.engine.source.GreyNoise
import com.nordinary.hush.engine.source.PinkNoise
import com.nordinary.hush.engine.source.RainSource
import com.nordinary.hush.engine.source.RumbleSource
import com.nordinary.hush.engine.source.SoundSource
import com.nordinary.hush.engine.source.SoundSourceFactory
import com.nordinary.hush.engine.source.SurfSource
import com.nordinary.hush.engine.source.VioletNoise
import com.nordinary.hush.engine.source.WhiteNoise
import com.nordinary.hush.engine.source.WindSource
import com.nordinary.hush.engine.source.recorded.ClipLoader
import com.nordinary.hush.engine.source.recorded.RecordedSourceFactory
import com.nordinary.hush.engine.source.recorded.RecordedSpec
import com.nordinary.hush.models.Credit
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.Text

/**
 * The sounds that ship with Hush. Sound ids are stored in presets and must never change.
 */
object SoundCatalog {

  val entries: List<Entry> = listOf(
    noise("noise.white", R.string.sound_noise_white, R.string.sound_noise_white_description, ::WhiteNoise),
    noise("noise.pink", R.string.sound_noise_pink, R.string.sound_noise_pink_description, ::PinkNoise),
    noise("noise.brown", R.string.sound_noise_brown, R.string.sound_noise_brown_description, ::BrownNoise),
    noise("noise.grey", R.string.sound_noise_grey, R.string.sound_noise_grey_description, ::GreyNoise),
    noise("noise.blue", R.string.sound_noise_blue, R.string.sound_noise_blue_description, ::BlueNoise),
    noise("noise.violet", R.string.sound_noise_violet, R.string.sound_noise_violet_description, ::VioletNoise),
    generated(
      "texture.wind",
      SoundGroup.NATURE,
      R.string.sound_texture_wind,
      R.string.sound_texture_wind_description,
      R.drawable.ic_sound_wind,
      ::WindSource,
    ),
    generated(
      "texture.rumble",
      SoundGroup.WATER,
      R.string.sound_texture_rumble,
      R.string.sound_texture_rumble_description,
      R.drawable.ic_sound_rumble,
      ::RumbleSource,
    ),
    generated(
      "texture.surf",
      SoundGroup.WATER,
      R.string.sound_texture_surf,
      R.string.sound_texture_surf_description,
      R.drawable.ic_sound_surf,
      ::SurfSource,
    ),
    generated(
      "texture.rain",
      SoundGroup.WATER,
      R.string.sound_texture_rain,
      R.string.sound_texture_rain_description,
      R.drawable.ic_sound_rain,
      ::RainSource,
    ),
  ) + recordedSounds

  private val entriesById = entries.associateBy { it.info.id }

  fun find(soundId: String): Entry? = entriesById[soundId]

  private fun noise(
    id: String,
    @StringRes nameRes: Int,
    @StringRes descriptionRes: Int,
    generator: (Int, Long) -> SoundSource,
  ) = generated(
    id,
    SoundGroup.NOISE,
    nameRes,
    descriptionRes,
    R.drawable.ic_sound_noise,
    generator,
    speedAdjustable = false,
  )

  private fun generated(
    id: String,
    group: SoundGroup,
    @StringRes nameRes: Int,
    @StringRes descriptionRes: Int,
    @DrawableRes iconRes: Int,
    generator: (Int, Long) -> SoundSource,
    speedAdjustable: Boolean = true,
  ) = Entry(
    SoundInfo(id, group, Text.Res(nameRes), Text.Res(descriptionRes), iconRes, speedAdjustable = speedAdjustable),
    Source.Generated(generator),
  )

  /**
   * A sound recorded from the works in [credits].
   */
  internal fun recorded(
    id: String,
    group: SoundGroup,
    @StringRes nameRes: Int,
    @StringRes descriptionRes: Int,
    @DrawableRes iconRes: Int,
    credits: List<Credit>,
    spec: RecordedSpec,
  ) = Entry(
    SoundInfo(id, group, Text.Res(nameRes), Text.Res(descriptionRes), iconRes, credits),
    Source.Recorded(spec),
  )

  class Entry(val info: SoundInfo, val source: Source) {

    /**
     * Returns the factory of this sound's sources. Recorded sounds load their clips through
     * [loader].
     */
    fun sourceFactory(loader: ClipLoader): SoundSourceFactory = when (source) {
      is Source.Generated -> SoundSourceFactory { sampleRate, seed -> source.generator(sampleRate, seed) }
      is Source.Recorded -> RecordedSourceFactory(source.spec, loader)
    }
  }

  sealed interface Source {
    class Generated(val generator: (Int, Long) -> SoundSource) : Source

    class Recorded(val spec: RecordedSpec) : Source
  }
}
