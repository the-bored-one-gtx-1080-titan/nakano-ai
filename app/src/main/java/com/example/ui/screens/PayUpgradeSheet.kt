package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.example.R
import com.example.billing.BillingConnectionStatus
import com.example.billing.BillingUiState
import com.example.model.GeminiModels
import com.example.model.NakanoSister
import com.example.model.SubscriptionTier

private const val DESKTOP_PAY_PORTAL_URL = "https://nakanoai.github.io/#pay"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayUpgradeSheet(
  sister: NakanoSister,
  isDark: Boolean,
  entitledTier: SubscriptionTier,
  highlightedTier: SubscriptionTier?,
  trialTurnsRemaining: Int,
  billingState: BillingUiState,
  onDismiss: () -> Unit,
  onStartPlayPurchase: (Activity, SubscriptionTier) -> Unit,
  onRestorePurchases: () -> Unit,
  onOpenTryModels: (String?) -> Unit,
  onDismissBillingMessage: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val context = LocalContext.current
  val activity = context as? Activity

  BackHandler(onBack = onDismiss)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp)
        .testTag("pay_upgrade_sheet"),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Text(
        text = stringResource(R.string.pay_sheet_title),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = stringResource(R.string.pay_sheet_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      // Try-the-Model Teaser Banner
      Surface(
        onClick = {
          val previewModel = if (highlightedTier == SubscriptionTier.VIP) {
            GeminiModels.VIP_MODEL
          } else {
            GeminiModels.PRO_MODEL
          }
          onDismiss()
          onOpenTryModels(previewModel)
        },
        color = sister.containerColor(isDark).copy(alpha = 0.55f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, sister.accentColor.copy(alpha = 0.45f)),
        modifier = Modifier
          .fillMaxWidth()
          .minimumInteractiveComponentSize()
          .testTag("pay_try_models_banner"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Science,
            contentDescription = null,
            tint = sister.accentColor,
            modifier = Modifier.size(22.dp),
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.pay_try_banner_cta, trialTurnsRemaining),
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = sister.accentColor,
            )
            Text(
              text = "Test Gemini 3.8 Flash & 4 Hydrogen with any sister before purchasing.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (!billingState.errorMessage.isNullOrBlank()) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.ErrorOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
              text = billingState.errorMessage,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismissBillingMessage) {
              Text(stringResource(R.string.studio_dismiss))
            }
          }
        }
      } else if (!billingState.statusMessage.isNullOrBlank()) {
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = billingState.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp),
          )
        }
      }

      // Free Tier Card
      TierPlanCard(
        tier = SubscriptionTier.FREE,
        priceLabel = SubscriptionTier.FREE.fallbackPriceLabel,
        features = listOf(
          "Gemini 3.5 Flash-Lite unlimited with your API key",
          "All 5 Nakano sisters & canon dossiers",
          "Google Sign-In cloud history & seasonal editions",
          "3 free trial turns in the Try-the-Model Playground",
        ),
        accent = MaterialTheme.colorScheme.onSurfaceVariant,
        isCurrentOrOwned = entitledTier == SubscriptionTier.FREE,
        isUnlocked = true,
        isHighlighted = highlightedTier == SubscriptionTier.FREE,
        isBusy = false,
        onUpgradeClick = null,
      )

      // Supporter Pro Card
      val proPrice = billingState.offers[SubscriptionTier.PRO]?.formattedPrice
        ?: SubscriptionTier.PRO.fallbackPriceLabel
      TierPlanCard(
        tier = SubscriptionTier.PRO,
        priceLabel = proPrice,
        features = listOf(
          "Unlocks Gemini 3.8 Flash for deeper canon nuance",
          "Faster reasoning on Sengoku trivia & math tutoring",
          "Syncs Supporter Pro tier to your Google account",
        ),
        accent = sister.accentColor,
        isCurrentOrOwned = entitledTier == SubscriptionTier.PRO,
        isUnlocked = entitledTier.level >= SubscriptionTier.PRO.level,
        isHighlighted = highlightedTier == SubscriptionTier.PRO,
        isBusy = billingState.isPurchaseBusy,
        onUpgradeClick = if (entitledTier.level < SubscriptionTier.PRO.level && activity != null) {
          { onStartPlayPurchase(activity, SubscriptionTier.PRO) }
        } else null,
      )

      // VIP Legendary Card
      val vipPrice = billingState.offers[SubscriptionTier.VIP]?.formattedPrice
        ?: SubscriptionTier.VIP.fallbackPriceLabel
      TierPlanCard(
        tier = SubscriptionTier.VIP,
        priceLabel = vipPrice,
        features = listOf(
          "Unlocks Gemini 4 Hydrogen (VIP Legendary Tier)",
          "Full access to 3.5 Flash-Lite, 3.8 Flash & 4 Hydrogen",
          "Best canon memory continuity & multi-turn prose",
        ),
        accent = Color(0xFFF59E0B),
        isCurrentOrOwned = entitledTier == SubscriptionTier.VIP,
        isUnlocked = entitledTier == SubscriptionTier.VIP,
        isHighlighted = highlightedTier == SubscriptionTier.VIP,
        isBusy = billingState.isPurchaseBusy,
        onUpgradeClick = if (entitledTier.level < SubscriptionTier.VIP.level && activity != null) {
          { onStartPlayPurchase(activity, SubscriptionTier.VIP) }
        } else null,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onRestorePurchases,
          enabled = !billingState.isPurchaseBusy,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("restore_play_purchases_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.pay_restore_button),
            maxLines = 1,
          )
        }

        OutlinedButton(
          onClick = {
            runCatching {
              context.startActivity(Intent(Intent.ACTION_VIEW, DESKTOP_PAY_PORTAL_URL.toUri()))
            }
          },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("open_web_checkout_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "Web Portal",
            maxLines = 1,
          )
        }
      }

      if (billingState.connectionStatus == BillingConnectionStatus.UNAVAILABLE) {
        Text(
          text = "Running a sideloaded APK or non-Play device? Google Play Billing requires installing from Google Play, or use the Web Portal to upgrade on desktop.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun TierPlanCard(
  tier: SubscriptionTier,
  priceLabel: String,
  features: List<String>,
  accent: Color,
  isCurrentOrOwned: Boolean,
  isUnlocked: Boolean,
  isHighlighted: Boolean,
  isBusy: Boolean,
  onUpgradeClick: (() -> Unit)?,
) {
  val borderWidth = if (isHighlighted || isCurrentOrOwned) 1.5.dp else 1.dp
  val borderColor = when {
    isCurrentOrOwned -> accent
    isHighlighted -> accent
    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
  }

  Surface(
    color = if (isHighlighted || isCurrentOrOwned) {
      accent.copy(alpha = 0.08f)
    } else {
      MaterialTheme.colorScheme.surfaceContainerLow
    },
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(borderWidth, borderColor),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("pay_tier_card_${tier.name.lowercase()}"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (tier == SubscriptionTier.VIP) {
            Icon(
              imageVector = Icons.Rounded.WorkspacePremium,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(20.dp),
            )
          } else if (tier == SubscriptionTier.PRO) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(18.dp),
            )
          }
          Column {
            Text(
              text = tier.displayName,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = accent,
            )
            Text(
              text = priceLabel,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        if (isCurrentOrOwned) {
          Surface(color = accent, shape = CircleShape) {
            Text(
              text = stringResource(R.string.pay_active_badge),
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = if (tier == SubscriptionTier.VIP) Color.Black else Color.White,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        } else if (isUnlocked) {
          Surface(color = accent.copy(alpha = 0.16f), shape = CircleShape) {
            Text(
              text = "Included",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = accent,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        features.forEach { bullet ->
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = bullet,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      if (onUpgradeClick != null) {
        Button(
          onClick = onUpgradeClick,
          enabled = !isBusy,
          colors = ButtonDefaults.buttonColors(
            containerColor = accent,
            contentColor = if (tier == SubscriptionTier.VIP) Color.Black else Color.White,
          ),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("subscribe_play_${tier.name.lowercase()}_button"),
        ) {
          if (isBusy) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
            )
          } else {
            Text(
              text = "Unlock ${tier.displayName} via Google Play",
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }
    }
  }
}
