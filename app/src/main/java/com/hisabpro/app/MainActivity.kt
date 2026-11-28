package com.hisabpro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HisabProApp() }
    }
}

private data class HomeTab(val label: String, val icon: ImageVector)
private val tabs = listOf(
    HomeTab("Home", Icons.Default.Store),
    HomeTab("Sales", Icons.Default.ReceiptLong),
    HomeTab("Stock", Icons.Default.Inventory2),
    HomeTab("Parties", Icons.Default.People),
    HomeTab("Reports", Icons.Default.Assessment)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HisabProApp() {
    var selectedTab by remember { mutableIntStateOf(0) }
    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(title = {
                    Column {
                        Text("HisabPro", fontWeight = FontWeight.Bold)
                        Text("Business hisaab, aasaan", fontSize = 12.sp, color = Color.Gray)
                    }
                })
            },
            bottomBar = {
                NavigationBar {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        ) { padding ->
            when (selectedTab) {
                0 -> DashboardScreen(Modifier.padding(padding))
                1 -> PlaceholderScreen("Sales", "Sales invoices aur payment records yahan honge.", Modifier.padding(padding))
                2 -> PlaceholderScreen("Stock", "Products, purchase entries aur stock adjustment yahan honge.", Modifier.padding(padding))
                3 -> PlaceholderScreen("Parties", "Customers aur suppliers ke records yahan honge.", Modifier.padding(padding))
                else -> PlaceholderScreen("Reports", "Sales, purchase, due aur stock reports yahan hongi.", Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun DashboardScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize().background(Color(0xFFF6F7F9)),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Namaste! 👋", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("Aaj ka business overview", color = Color.Gray)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryCard("Aaj ki sale", "₹0.00", Color(0xFFE8F5E9), Modifier.weight(1f))
                SummaryCard("Kul udhaar", "₹0.00", Color(0xFFFFF3E0), Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryCard("Total products", "0", Color(0xFFE3F2FD), Modifier.weight(1f))
                SummaryCard("Low stock", "0", Color(0xFFFCE4EC), Modifier.weight(1f))
            }
        }
        item {
            Text("Quick actions", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("＋  New sale invoice") }
                    OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("＋  Add product") }
                    OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("＋  Add customer / supplier") }
                }
            }
        }
        item {
            Text("Recent activity", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                    Text("Abhi koi transaction nahi hai.", color = Color.Gray)
                }
            }
        }
        item { Text("GST billing include nahi hai, jaisa aapne kaha tha.", color = Color.Gray, fontSize = 12.sp) }
    }
}

@Composable
private fun SummaryCard(title: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = tint), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = Color.DarkGray, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlaceholderScreen(title: String, description: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize(), color = Color(0xFFF6F7F9)) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(description, color = Color.Gray)
            Text("Initial project setup complete. Features step by step add honge.", fontSize = 13.sp)
        }
    }
}
