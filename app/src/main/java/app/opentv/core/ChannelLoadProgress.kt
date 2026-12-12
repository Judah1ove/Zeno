package app.opentv.core

/** Null percentage means no total is known yet; counts are observations, never estimates. */
data class ChannelLoadProgress(val percent: Int? = null, val channelCount: Int? = null,
    val processedEntries: Int? = null, val totalEntries: Int? = null) {
    companion object {
        /** Processing may reach 99; only the successful catalogue commit reports 100. */
        fun processing(processed: Int, total: Int, channels: Int) = ChannelLoadProgress(
            if(total>0) (processed*100L/total).toInt().coerceIn(0,99) else 0,
            channels, processed, total)
    }
}
