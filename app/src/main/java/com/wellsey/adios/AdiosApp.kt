package com.wellsey.adios

import android.app.Application
import com.wellsey.adios.net.AdiosDownloader
import com.wellsey.adios.potoken.PoTokenProviderImpl
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor
import java.util.Locale

class AdiosApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this

        val locale = Locale.getDefault()
        val country = locale.country.ifBlank { "GB" }
        NewPipe.init(
            AdiosDownloader.instance,
            Localization(locale.language.ifBlank { "en" }, country),
            ContentCountry(country),
        )
        YoutubeStreamExtractor.setPoTokenProvider(PoTokenProviderImpl)
    }

    companion object {
        lateinit var instance: AdiosApp
            private set
    }
}
