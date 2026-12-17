package com.nordinary.hush.engine.source.recorded

import com.nordinary.hush.engine.source.SoundSource

/**
 * A recorded sound: an optional looping bed plus layers of randomly placed one-shots. [onRelease] runs when the
 * mixer releases the source. Its speed sets the speed of the bed and the gaps between one-shots.
 */
internal class RecordedSource(
  private val bed: BedLoop?,
  private val layers: List<ClipLayer>,
  private val onRelease: () -> Unit = {},
) : SoundSource {

  override fun render(out: FloatArray, frames: Int) {
    out.fill(0F, 0, frames * 2)
    bed?.addTo(out, frames)
    for (i in layers.indices) layers[i].addTo(out, frames)
  }

  override fun setSpeed(speed: Float) {
    bed?.setSpeed(speed)
    for (i in layers.indices) layers[i].setSpeed(speed)
  }

  override fun release() = onRelease()
}
