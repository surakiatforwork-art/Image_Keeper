package com.branchphotovault

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.branchphotovault.data.model.BranchListItem
import com.branchphotovault.ui.viewmodel.BranchListUiState
import com.branchphotovault.ui.screens.BranchListContent
import org.junit.Assert.assertTrue
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.branchphotovault.ui.screens.GallerySearchDock
import com.branchphotovault.ui.screens.GalleryRibbonHeader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GallerySearchDockTest {
    @get:Rule val compose=createComposeRule()

    @Test fun searchIsAlwaysVisibleAndClearsWithoutCollapsing() {
        var query by mutableStateOf("")
        var keyboardVisible by mutableStateOf(false)
        compose.setContent {
            MaterialTheme { GallerySearchDock(query,{query=it},keyboardVisible) }
        }
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsNotFocused()
        compose.onNode(hasSetTextAction()).performClick().performTextInput("497")
        compose.runOnIdle { assertEquals("497",query); keyboardVisible=true }
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("ค้นหา").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("497",query); keyboardVisible=false }
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithContentDescription("ล้างคำค้นหา").performClick()
        compose.runOnIdle { assertEquals("",query) }
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithContentDescription("ปิดการค้นหา").assertDoesNotExist()
        compose.onNodeWithContentDescription("ค้นหาร้าน").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performClick().performTextInput("7-11 497")
        compose.runOnIdle { assertEquals("7-11 497",query) }
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.runOnIdle { assertEquals("7-11 497",query) }
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    @Test fun compactResultsStayNearBottomAndAreClickable() {
        var opened=""
        val row=BranchListItem("7-ELEVEN","1600","Test branch",null,null,null,3)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxWidth().height(250.dp).testTag("resultArea")) {
                    BranchListContent(BranchListUiState(searchText="1600",branches=listOf(row)),
                        compactSearch=true,onToggleAccountFilter={},onClearAccountFilters={},
                        onSortChange={},onOnlyWithPhotosChange={},onBranchClick={_,code->opened=code})
                }
            }
        }
        compose.onNodeWithText("รายการสาขา").assertDoesNotExist()
        val area=compose.onNodeWithTag("resultArea").fetchSemanticsNode().boundsInRoot
        val result=compose.onNodeWithText("Test branch").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("One result should stay in lower half of the available list",result.center.y>area.center.y)
        compose.onNodeWithText("Test branch").performClick()
        compose.runOnIdle { assertEquals("1600",opened) }
    }

    @Test fun addBranchMovedToOverflow() {
        var added=0
        compose.setContent {
            MaterialTheme { GalleryRibbonHeader(false,false,{}, {}, {added++}) }
        }
        compose.onNodeWithText("เพิ่มรายการร้าน").assertDoesNotExist()
        compose.onNodeWithContentDescription("เมนูเพิ่มเติม").performClick()
        compose.onNodeWithText("รีเฟรชรายการสาขา").assertIsDisplayed()
        compose.onNodeWithText("ตั้งค่า").assertIsDisplayed()
        compose.onNodeWithText("เพิ่มรายการร้าน").performClick()
        compose.runOnIdle { assertEquals(1,added) }
    }
}
