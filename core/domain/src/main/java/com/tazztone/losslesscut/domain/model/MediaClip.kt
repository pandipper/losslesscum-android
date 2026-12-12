package com.tazztone.losslesscut.domain.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.UUID

public object UuidSerializer : KSerializer<UUID> {
    public override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("UUID", PrimitiveKind.STRING)
    public override fun serialize(encoder: Encoder, value: UUID): Unit = encoder.encodeString(value.toString())
    public override fun deserialize(decoder: Decoder): UUID = UUID.fromString(decoder.decodeString())
}

@Serializable
public enum class SegmentAction { KEEP, DISCARD }

@Serializable
public data class TrimSegment(
    @Serializable(with = UuidSerializer::class)
    public val id: UUID = UUID.randomUUID(),
    public val startMs: Long,
    public val endMs: Long,
    public val action: SegmentAction = SegmentAction.KEEP,
    /**
     * Pinned segment. A locked segment keeps both edges fixed: dragging a handle inside it does
     * nothing, and the edit actions (remove/trim) are hidden. Unlocking is only possible from the
     * toolbar toggle, never by touching the segment, so a stray tap cannot widen a cut the user
     * already approved.
     *
     * Defaults to false so previously saved sessions deserialize unchanged.
     */
    public val isLocked: Boolean = false,
    /**
     * Merge group this segment belongs to, or null when it exports on its own.
     *
     * Segments sharing a group id are written into one file, whatever the export dialog's
     * combined/separate choice says. The group is an explicit instruction from the merge button,
     * so it outranks the dialog default instead of being a hint the dialog can override.
     *
     * Defaults to null so previously saved sessions deserialize unchanged.
     */
    public val mergeGroupId: Int? = null
)

@Serializable
public data class MediaTrack(
    public val id: Int,
    public val mimeType: String,
    public val isVideo: Boolean,
    public val isAudio: Boolean,
    public val language: String? = null,
    public val title: String? = null,
    public val channelCount: Int = 0,
    public val sampleRate: Int = 0
)

@Serializable
public data class MediaClip(
    @Serializable(with = UuidSerializer::class)
    public val id: UUID = UUID.randomUUID(),
    public val uri: String,
    public val fileName: String,
    public val durationMs: Long,
    public val width: Int,
    public val height: Int,
    public val videoMime: String?,
    public val audioMime: String?,
    public val sampleRate: Int,
    public val channelCount: Int,
    public val fps: Float,
    public val rotation: Int,
    public val isAudioOnly: Boolean,
    public val segments: List<TrimSegment> = listOf(TrimSegment(startMs = 0, endMs = durationMs)),
    public val availableTracks: List<MediaTrack> = emptyList()
)
