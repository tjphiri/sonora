package org.sonorahq.sonora.model

import coil3.key.Keyer
import coil3.map.Mapper
import coil3.request.Options
import java.io.File
import org.sonorahq.sonora.core.coverKey

/** The picture at [address], which a list hands to Coil instead of the bare address. */
data class Cover(val address: String)

/** Reads a picture that came with a download from its file, and any other from the network. */
object CoverMapper : Mapper<Cover, Any> {
    override fun map(data: Cover, options: Options): Any =
        Core.sonora?.offlineCover(data.address)?.let(::File) ?: data.address
}

/** Keeps a picture under its address without the sign-in some servers put into it. */
object CoverKeyer : Keyer<Cover> {
    override fun key(data: Cover, options: Options): String = coverKey(data.address)
}
