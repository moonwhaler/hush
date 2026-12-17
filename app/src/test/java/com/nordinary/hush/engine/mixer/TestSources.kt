package com.nordinary.hush.engine.mixer

import com.nordinary.hush.engine.source.SoundSource

/**
 * Renders a constant value on both channels and counts its calls.
 */
class ConstantSource(private val value: Float) : SoundSource {
  @Volatile var renderCalls = 0

  @Volatile var released = false

  @Volatile var lastSpeed = 1F

  override fun setSpeed(speed: Float) {
    lastSpeed = speed
  }

  override fun render(out: FloatArray, frames: Int) {
    renderCalls++
    out.fill(value, 0, frames * 2)
  }

  override fun release() {
    released = true
  }
}
