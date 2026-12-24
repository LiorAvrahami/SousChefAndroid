package com.lioravrahami.souschef

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.ui.components.AmountCardView
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.CardSize
import com.lioravrahami.souschef.ui.components.ExperimentCard
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.ScoreLine
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class ComponentShotsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun gallery() = rule.show {
        SousScreen("Components", onBack = {}) { padding ->
            Column(Modifier.padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val water = AmountView("1¾ cups + 1 tbsp", "440 g", "1¾ cups + 1 tbsp", gramsEstimated = true)
                AmountCardView(AmountCard(0, "water", water, usual = AmountView("1¾ cups", "420 g", "1¾ cups")))
                AmountCardView(AmountCard(1, "salt", AmountView("1 tsp", "6 g", "1 tsp")), size = CardSize.MEDIUM)
                AmountCardView(AmountCard(2, "eggs", AmountView("2", "100 g", counted = true, gramsEstimated = true)), size = CardSize.MEDIUM)
                ExperimentCard("Today's experiment", ExperimentPlan("v", emptyList(), "Last time it was a bit dry, so let's see what a little more water does."), emptyList())
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ScoreBadge(8.5); ScoreBadge(6.0); ScoreBadge(3.5); ScoreBadge(null)
                    ScoreLine(listOf(6.0, 7.0, 5.5, 7.5, 8.5), Modifier.width(90.dp).height(44.dp))
                }
                BigButton("Quiet", {}, role = ButtonRole.QUIET)
                GiantButton("Start 15:00", {}, role = ButtonRole.TIMER, icon = SousIcons.Timer)
            }
        }
    }

    @Test
    fun components() {
        gallery()
        Shots.save(rule, "components")
    }

    @Test
    @Config(qualifiers = Shots.PHONE_DARK)
    fun componentsDark() {
        gallery()
        Shots.save(rule, "components_dark")
    }
}
