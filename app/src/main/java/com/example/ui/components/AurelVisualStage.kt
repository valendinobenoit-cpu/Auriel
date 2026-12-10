package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.AgendaItem
import com.example.model.ButlerVisualStage
import com.example.model.MarketSnapshot
import com.example.model.MorningBriefing
import com.example.model.VisualCardType
import com.example.model.WeatherSnapshot
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.PureWhite
import com.example.ui.theme.VioletOpinion
import java.util.Locale

@Composable
fun AurelVisualStagePanel(
    stage: ButlerVisualStage,
    weather: WeatherSnapshot?,
    markets: MarketSnapshot?,
    agendaItems: List<AgendaItem>,
    morningBriefing: MorningBriefing?,
    onDismiss: () -> Unit,
    onOpenBriefingTab: () -> Unit,
    mediaConsentGranted: Boolean = true,
    onRequirePrivacyConsent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    AnimatedVisibility(
        visible = stage.cardType != VisualCardType.NONE,
        enter = fadeIn() + slideInVertically { it / 4 },
        exit = fadeOut(),
        modifier = modifier
    ) {
        GlassPanel(
            highlighted = true,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val icon = when (stage.cardType) {
                        VisualCardType.WEATHER -> if ((weather?.weatherCode ?: 0) <= 2) Icons.Outlined.WbSunny else Icons.Outlined.Cloud
                        VisualCardType.NEWS -> Icons.Outlined.Newspaper
                        VisualCardType.FINANCE -> Icons.Outlined.ShowChart
                        VisualCardType.AGENDA -> Icons.Outlined.EventNote
                        VisualCardType.TOPIC_PHOTO -> Icons.Outlined.PhotoLibrary
                        VisualCardType.BRIEFING -> Icons.Outlined.WbSunny
                        VisualCardType.NONE -> Icons.Outlined.Cloud
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = IceBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stage.title.ifBlank { "Scheda Visiva Aurel" },
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Chiudi scheda visiva",
                        tint = MutedSilver,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when (stage.cardType) {
                VisualCardType.WEATHER -> {
                    if (weather != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionBadge(
                                label = "Dati reali • ${weather.sourceLabel}",
                                accent = EmeraldVerified
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        val geoUri = Uri.parse(
                                            "geo:${weather.latitude},${weather.longitude}?q=${Uri.encode(weather.cityName)}"
                                        )
                                        val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
                                        runCatching { context.startActivity(mapIntent) }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Outlined.LocationOn, contentDescription = "Apri mappa località", tint = IceBlue, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Mappa", style = MaterialTheme.typography.labelSmall, color = IceBlue)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "${String.format(Locale.ITALIAN, "%.1f", weather.currentTempC)}°C",
                                    style = MaterialTheme.typography.displayMedium,
                                    color = PureWhite
                                )
                                Text(
                                    text = "${weather.conditionLabelIt} • Percepita ${String.format(Locale.ITALIAN, "%.1f", weather.apparentTempC)}°C",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BrushedSilver
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Umidità ${weather.humidityPercent}%", style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                                Text("Vento ${weather.windSpeedKmh} km/h", style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                            }
                        }
                        if (weather.hourly.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("Andamento prossime 24 ore", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                            SparklineCanvas(
                                values = weather.hourly.map { it.tempC },
                                lineColor = IceBlue
                            )
                        }
                    } else {
                        Text("Dati meteo non disponibili al momento.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                    }
                }

                VisualCardType.NEWS -> {
                    if (stage.highlightedNews.isEmpty()) {
                        Text("Nessuna notizia disponibile dai feed verificati.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                    } else {
                        stage.highlightedNews.forEach { article ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .clickable {
                                        if (mediaConsentGranted) {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(article.sourceUrl))
                                            context.startActivity(intent)
                                        } else {
                                            onRequirePrivacyConsent()
                                        }
                                    }
                            ) {
                                if (!article.imageUrl.isNullOrBlank() && mediaConsentGranted) {
                                    AsyncImage(
                                        model = article.imageUrl,
                                        contentDescription = article.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(136.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    SectionBadge(
                                        label = "Fotografia autentica • ${article.sourceName}",
                                        accent = EmeraldVerified
                                    )
                                    Spacer(Modifier.height(4.dp))
                                } else {
                                    SectionBadge(
                                        label = if (!mediaConsentGranted && !article.imageUrl.isNullOrBlank()) {
                                            "Media esterni in attesa di consenso • ${article.sourceName}"
                                        } else {
                                            "Fonte verificata • ${article.sourceName}"
                                        },
                                        accent = if (mediaConsentGranted) EmeraldVerified else AmberForecast
                                    )
                                    Spacer(Modifier.height(4.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = article.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PureWhite,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = "Apri fonte originale",
                                        tint = IceBlue,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                VisualCardType.FINANCE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionBadge(label = "Grafico dati reali • BCE", accent = EmeraldVerified)
                        SectionBadge(label = "Illustrazione concettuale", accent = VioletOpinion)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (stage.showConceptualFinanceArt) {
                        Image(
                            painter = painterResource(id = R.drawable.img_finance_illustration),
                            contentDescription = "Illustrazione concettuale mercati finanziari",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(114.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    if (markets != null && markets.rates.isNotEmpty()) {
                        val primaryRate = markets.rates.first()
                        Text(
                            text = "${primaryRate.pair}: ${String.format(Locale.US, "%.4f", primaryRate.rate)}",
                            style = MaterialTheme.typography.titleLarge,
                            color = PureWhite
                        )
                        SparklineCanvas(values = primaryRate.history, lineColor = IceBlue)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            markets.rates.drop(1).take(3).forEach { r ->
                                Column {
                                    Text(r.pair, style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                                    Text(
                                        String.format(Locale.US, "%.3f", r.rate),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PureWhite
                                    )
                                }
                            }
                        }
                    } else {
                        Text("Quotazioni di mercato non disponibili.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                    }
                }

                VisualCardType.TOPIC_PHOTO -> {
                    val wiki = stage.wikipediaVisual
                    if (wiki != null) {
                        if (!wiki.imageUrl.isNullOrBlank() && mediaConsentGranted) {
                            AsyncImage(
                                model = wiki.imageUrl,
                                contentDescription = wiki.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        SectionBadge(
                            label = if (mediaConsentGranted) {
                                "Fotografia autentica • Wikipedia / Wikimedia"
                            } else {
                                "Media esterni bloccati prima del consenso"
                            },
                            accent = if (mediaConsentGranted) EmeraldVerified else AmberForecast
                        )
                        Spacer(Modifier.height(8.dp))
                        if (wiki.extract.isNotBlank()) {
                            Text(
                                text = wiki.extract,
                                style = MaterialTheme.typography.bodyMedium,
                                color = BrushedSilver,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    if (mediaConsentGranted) {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(wiki.sourceUrl)))
                                    } else {
                                        onRequirePrivacyConsent()
                                    }
                                }
                            ) {
                                Text("Consulta fonte", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = "Apri Wikipedia",
                                    tint = IceBlue,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    val geoUri = Uri.parse("geo:0,0?q=${Uri.encode(wiki.title)}")
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, geoUri)) }
                                }
                            ) {
                                Icon(Icons.Outlined.LocationOn, contentDescription = "Cerca su Mappa", tint = BrushedSilver, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Mappa", style = MaterialTheme.typography.labelSmall, color = BrushedSilver)
                            }
                        }
                    } else {
                        Text(
                            text = stage.subtitle.ifBlank { "Nessuna fotografia verificata trovata per questo argomento." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrushedSilver
                        )
                    }
                }

                VisualCardType.AGENDA -> {
                    val pending = agendaItems.filter { !it.completed }.take(4)
                    if (pending.isEmpty()) {
                        Text("Nessun impegno o promemoria attivo.", style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                    } else {
                        pending.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(item.title, style = MaterialTheme.typography.bodyLarge, color = PureWhite, modifier = Modifier.weight(1f))
                                Text(item.priority, style = MaterialTheme.typography.labelSmall, color = AmberForecast)
                            }
                        }
                    }
                }

                VisualCardType.BRIEFING -> {
                    Image(
                        painter = painterResource(id = R.drawable.img_briefing_header),
                        contentDescription = "Illustrazione alba del briefing mattutino",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(114.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                    SectionBadge(label = "Illustrazione editoriale • Briefing 12 punti", accent = VioletOpinion)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = morningBriefing?.spokenScript ?: stage.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrushedSilver,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Apri il briefing completo nella Dashboard →",
                        style = MaterialTheme.typography.labelMedium,
                        color = IceBlue,
                        modifier = Modifier.clickable(onClick = onOpenBriefingTab)
                    )
                }

                VisualCardType.NONE -> {}
            }
        }
    }
}
