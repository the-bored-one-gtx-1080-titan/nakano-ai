package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.NakanoSister
import com.example.model.SubscriptionTier

@Composable
fun SubscriptionManager(
  userEmail: String?,
  entitledTier: SubscriptionTier,
  trialTurnsRemaining: Int,
  sister: NakanoSister,
  isDark: Boolean,
  onOpenPayPage: (SubscriptionTier) -> Unit,
  onOpenTryModels: () -> Unit,
) {
  val isOwner = userEmail?.lowercase()?.trim() == SubscriptionTier.OWNER_VIP_EMAIL
  val currentTierLabel = when (entitledTier) {
    SubscriptionTier.VIP -> "Legendary VIP Pro Tier"
    SubscriptionTier.PRO -> "Supporter Pro Tier"
    SubscriptionTier.FREE -> "Free Tier (Flash-Lite)"
  }
  val tierAccent = when (entitledTier) {
    SubscriptionTier.VIP -> Color(0xFFF59E0B)
    SubscriptionTier.PRO -> sister.accentColor
    SubscriptionTier.FREE -> MaterialTheme.colorScheme.onSurfaceVariant
  }

  Surface(
    color = sister.containerColor(isDark).copy(alpha = 0.52f),
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(1.dp, tierAccent.copy(alpha = 0.38f)),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("subscription_manager_card"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Text(
            text = "Subscription Tier",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (entitledTier == SubscriptionTier.VIP) {
              Icon(
                imageVector = Icons.Rounded.WorkspacePremium,
                contentDescription = null,
                tint = tierAccent,
                modifier = Modifier.size(18.dp),
              )
            }
            Text(
              text = currentTierLabel,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = tierAccent,
            )
          }
        }
        if (entitledTier == SubscriptionTier.FREE) {
          Button(
            onClick = { onOpenPayPage(SubscriptionTier.PRO) },
            colors = ButtonDefaults.buttonColors(
              containerColor = sister.accentColor,
              contentColor = Color.White,
            ),
            shape = CircleShape,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("go_pro_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              modifier = Modifier.size(16.dp).padding(end = 4.dp),
            )
            Text("Go Pro")
          }
        } else if (entitledTier == SubscriptionTier.PRO && !isOwner) {
          Button(
            onClick = { onOpenPayPage(SubscriptionTier.VIP) },
            colors = ButtonDefaults.buttonColors(
              containerColor = Color(0xFFF59E0B),
              contentColor = Color.Black,
            ),
            shape = CircleShape,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("upgrade_vip_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.WorkspacePremium,
              contentDescription = null,
              modifier = Modifier.size(16.dp).padding(end = 4.dp),
            )
            Text("Go VIP")
          }
        }
      }

      Text(
        text = when {
          isOwner -> "Owner Account: Full unrestricted access to all Gemini models and VIP privileges."
          entitledTier == SubscriptionTier.FREE -> "Free Tier active (Gemini 3.5 Flash-Lite). Upgrade on the Pay page or test higher models in Try-the-Model."
          entitledTier == SubscriptionTier.PRO -> "Supporter Pro active (Gemini 3.8 Flash). Upgrade on the Pay page to unlock Gemini 4 Hydrogen."
          else -> "Legendary VIP Pro active. Enjoy full access to Gemini 4 Hydrogen & 3.8 Flash."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (entitledTier != SubscriptionTier.VIP) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = onOpenTryModels,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("try_models_cta_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Science,
              contentDescription = null,
              modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text("Try Models ($trialTurnsRemaining/3)", maxLines = 1)
          }

          OutlinedButton(
            onClick = {
              onOpenPayPage(
                if (entitledTier == SubscriptionTier.FREE) SubscriptionTier.PRO else SubscriptionTier.VIP
              )
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("view_plans_cta_button"),
          ) {
            Text("View Plans", maxLines = 1)
          }
        }
      }
    }
  }
}
