package com.hisabpro.app

import android.app.Activity
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var db: HisabDatabase
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = HisabDatabase(this)
        setContent { HisabProApp(db) }
    }
    override fun onDestroy() {
        if (::db.isInitialized) db.close()
        super.onDestroy()
    }
}

private val money = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
private fun rupees(value: Double) = money.format(value)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HisabProApp(db: HisabDatabase) {
    LaunchedEffect(Unit) { db.purgeExpiredDeletedEntries() }
    var tab by remember { mutableIntStateOf(0) }
    val tabBackStack = remember { mutableStateListOf<Int>() }
    var showExitDialog by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var partyDueFilter by remember { mutableStateOf("ALL") }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<String?>(null) }
    var invoiceToExport by remember { mutableStateOf<LedgerEntry?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun navigateTo(destination: Int) {
        if (destination != tab) {
            tabBackStack.add(tab)
            tab = destination
        }
    }
    BackHandler(enabled = !showExitDialog) {
        if (tabBackStack.isNotEmpty()) {
            tab = tabBackStack.removeAt(tabBackStack.lastIndex)
        } else if (tab != 0) {
            tab = 0
        } else {
            showExitDialog = true
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val firebaseAuth = remember { FirebaseAuth.getInstance() }
    var signedInEmail by remember { mutableStateOf(firebaseAuth.currentUser?.email) }
    val googleSignInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            runCatching { task.getResult(ApiException::class.java) }
                .onSuccess { account ->
                    val credential = GoogleAuthProvider.getCredential(account.idToken, null)
                    firebaseAuth.signInWithCredential(credential)
                        .addOnSuccessListener {
                            signedInEmail = firebaseAuth.currentUser?.email
                            message = "Google account connected."
                        }
                        .addOnFailureListener { message = it.localizedMessage ?: "Firebase sign-in failed." }
                }
                .onFailure { message = it.localizedMessage ?: "Google sign-in cancelled or failed." }
        }
    }
    val startDriveBackup: () -> Unit = {
        coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { DriveBackup.upload(context, db.backupJson()) } }
                .onSuccess { message = it }
                .onFailure { message = it.localizedMessage ?: "Google Drive backup failed." }
        }
    }
    val restoreDriveBackup: () -> Unit = {
        coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { DriveBackup.downloadLatest(context) } }
                .onSuccess { pendingRestore = it; message = "Latest Drive backup downloaded. Confirm restore to replace local data." }
                .onFailure { message = it.localizedMessage ?: "Google Drive restore failed." }
        }
    }
    val startGoogleSignIn: () -> Unit = {
        val clientIdId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (clientIdId == 0) {
            message = "Firebase setup pending: enable Google sign-in and add the Web OAuth client ID in Firebase Console, then download the updated google-services.json."
        } else {
            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(context.getString(clientIdId))
                .requestEmail()
                .requestScopes(Scope("https://www.googleapis.com/auth/drive.appdata"))
                .build()
            googleSignInLauncher.launch(GoogleSignIn.getClient(context, options).signInIntent)
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(db.exportCsv().toByteArray()) }
                    ?: error("File could not be opened")
            }.onSuccess { message = "CSV report saved successfully." }
                .onFailure { message = it.message ?: "Export failed." }
        }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(db.backupJson().toByteArray()) }
                    ?: error("Backup file could not be opened")
            }.onSuccess { message = "Backup file saved. Choose Google Drive in the save window to keep it in your Gmail Drive." }
                .onFailure { message = it.message ?: "Backup failed." }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Backup file could not be opened")
            }.onSuccess { pendingRestore = it }
                .onFailure { message = it.message ?: "Could not read backup file." }
        }
    }
    val invoiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val entry = invoiceToExport
        if (uri != null && entry != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    val document = PdfDocument()
                    var pageNumber = 1
                    var page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
                    val paint = Paint().apply { textSize = 18f; isFakeBoldText = true }
                    val profile = context.getSharedPreferences("business_profile", 0)
                    val businessName = profile.getString("name", "HisabPro") ?: "HisabPro"
                    val businessPhone = profile.getString("phone", "") ?: ""
                    val businessAddress = profile.getString("address", "") ?: ""
                    page.canvas.drawText(businessName, 40f, 55f, paint)
                    paint.textSize = 12f; paint.isFakeBoldText = false
                    if (businessPhone.isNotBlank()) page.canvas.drawText("Phone: $businessPhone", 40f, 78f, paint)
                    var y = 94f
                    if (businessAddress.isNotBlank()) {
                        page.canvas.drawText(businessAddress.take(75), 40f, y, paint)
                        y += 22f
                    }
                    page.canvas.drawText("Date: ${entry.date}", 40f, y, paint)
                    y += 25f
                    page.canvas.drawText("Type: ${entry.type.replace('_', ' ')}", 40f, y, paint)
                    y += 25f
                    page.canvas.drawText("Party: ${entry.party.ifBlank { "Walk-in" }}".take(85), 40f, y, paint)
                    y += 35f
                    paint.isFakeBoldText = true
                    page.canvas.drawText("Item", 40f, y, paint)
                    page.canvas.drawText("Qty", 300f, y, paint)
                    page.canvas.drawText("Rate", 370f, y, paint)
                    page.canvas.drawText("Amount", 465f, y, paint)
                    paint.isFakeBoldText = false
                    y += 22f
                    val invoiceLines = db.getInvoiceLines(entry.id)
                    if (invoiceLines.isNotEmpty()) {
                        invoiceLines.forEach { line ->
                            if (y > 760f) {
                                document.finishPage(page)
                                pageNumber += 1
                                page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
                                y = 55f
                                page.canvas.drawText("Invoice continued", 40f, y, paint)
                                y += 30f
                            }
                            page.canvas.drawText(line.productName.take(38), 40f, y, paint)
                            page.canvas.drawText(line.quantity.toString(), 300f, y, paint)
                            page.canvas.drawText(rupees(line.rate), 370f, y, paint)
                            page.canvas.drawText(rupees(line.quantity * line.rate), 465f, y, paint)
                            y += 22f
                        }
                    } else if (entry.product.isNotBlank()) {
                        page.canvas.drawText(entry.product.take(38), 40f, y, paint)
                        page.canvas.drawText(entry.quantity.toString(), 300f, y, paint)
                        page.canvas.drawText(rupees(entry.rate), 370f, y, paint)
                        page.canvas.drawText(rupees(entry.amount), 465f, y, paint)
                        y += 22f
                    } else {
                        page.canvas.drawText("Payment / account entry", 40f, y, paint)
                        y += 22f
                    }
                    if (y > 735f) {
                        document.finishPage(page)
                        pageNumber += 1
                        page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
                        y = 55f
                    }
                    y += 18f
                    paint.isFakeBoldText = true
                    page.canvas.drawText("Total: ${rupees(entry.amount)}", 390f, y, paint)
                    y += 25f
                    paint.isFakeBoldText = false
                    page.canvas.drawText("Paid: ${rupees(entry.paid)}", 390f, y, paint)
                    y += 25f
                    page.canvas.drawText("Balance: ${rupees(entry.amount - entry.paid)}", 390f, y, paint)
                    y += 35f
                    page.canvas.drawText("Note: ${entry.note}".take(85), 40f, y, paint)
                    document.finishPage(page)
                    document.writeTo(output)
                    document.close()
                } ?: error("Could not create PDF file")
            }.onSuccess { message = "PDF receipt saved." }
                .onFailure { message = it.message ?: "PDF export failed." }
            invoiceToExport = null
        }
    }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); message = null }
    }
    MaterialTheme {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.AccountBalanceWallet, contentDescription = "HisabPro logo", tint = Color(0xFF1565C0), modifier = Modifier.size(30.dp))
                            Column {
                                Text("HisabPro", fontWeight = FontWeight.Bold)
                                Text("Business hisaab, aasaan", fontSize = 11.sp, color = Color.Gray)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    val items = listOf(
                        "Home" to Icons.Default.Home,
                        "Sales" to Icons.Default.ReceiptLong,
                        "Stock" to Icons.Default.Inventory2,
                        "Parties" to Icons.Default.People,
                        "Reports" to Icons.Default.Assessment,
                        "More" to Icons.Default.MoreVert
                    )
                    items.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { navigateTo(index) },
                            icon = { Icon(item.second, contentDescription = item.first) },
                            label = { Text(item.first) }
                        )
                    }
                }
            }
        ) { padding ->
            key(refresh) {
                when (tab) {
                    0 -> HomeScreen(db, Modifier.padding(padding), onNavigate = { destination, dueFilter -> partyDueFilter = dueFilter; navigateTo(destination) })
                    1 -> TransactionsScreen(db, Modifier.padding(padding), onChanged = { refresh++ }, onMessage = { message = it }, onInvoice = { entry -> invoiceToExport = entry; invoiceLauncher.launch("HisabPro-receipt-${entry.id}.pdf") })
                    2 -> StockScreen(db, Modifier.padding(padding), onChanged = { refresh++ }, onMessage = { message = it })
                    3 -> PartiesScreen(db, Modifier.padding(padding), initialDueFilter = partyDueFilter, onChanged = { refresh++ }, onMessage = { message = it })
                    4 -> ReportsScreen(db, Modifier.padding(padding), onExport = { csvLauncher.launch("HisabPro-report.csv") }, onBackup = { backupLauncher.launch("HisabPro-backup.json") }, onRestore = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }, signedInEmail = signedInEmail, onGoogleSignIn = startGoogleSignIn, onGoogleSignOut = { firebaseAuth.signOut(); GoogleSignIn.getClient(context, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()).signOut(); signedInEmail = null; message = "Google account signed out." }, onDriveBackup = startDriveBackup, onDriveRestore = restoreDriveBackup)
                    else -> MoreScreen(db, Modifier.padding(padding), onChanged = { refresh++ }, onMessage = { message = it })
                }
            }
        }
    }
    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Exit HisabPro?") },
            text = { Text("Kya aap app band karna chahte hain?") },
            confirmButton = {
                TextButton(onClick = { showExitDialog = false; (context as? Activity)?.finish() }) { Text("Yes, exit") }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) { Text("Stay in app") }
            }
        )
    }
    pendingRestore?.let { backupData ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup?") },
            text = { Text("Restore karne se is phone ka current HisabPro data replace ho jayega. Pehle current data ka backup rakh lein.") },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { db.restoreJson(backupData) }
                        .onSuccess { pendingRestore = null; refresh++; message = "Backup restored successfully." }
                        .onFailure { pendingRestore = null; message = it.message ?: "Restore failed." }
                }) { Text("Replace & restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun MoreScreen(db: HisabDatabase, modifier: Modifier, onChanged: () -> Unit, onMessage: (String) -> Unit) {
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<LedgerEntry?>(null) }
    val deleted = remember(refresh) { db.getDeletedEntries() }
    Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).padding(16.dp)) {
        Text("More", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Recycle Bin · deleted bills and payments", color = Color.Gray)
        Spacer(Modifier.height(12.dp))
        if (deleted.isEmpty()) EmptyCard("Recycle Bin khali hai.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(deleted) { entry ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.party.ifBlank { entry.type.replace('_',' ') }, fontWeight = FontWeight.SemiBold)
                            Text("${entry.date} · ${entry.type.replace('_',' ')}", color = Color.Gray, fontSize = 11.sp)
                            Text(rupees(entry.amount), fontWeight = FontWeight.Medium)
                        }
                        TextButton(onClick = { selected = entry }) { Text("Details") }
                        TextButton(onClick = {
                            runCatching { db.restoreDeletedEntry(entry.id) }
                                .onSuccess { refresh++; onChanged(); onMessage("Transaction restored.") }
                                .onFailure { onMessage(it.message ?: "Restore failed.") }
                        }) { Text("Restore") }
                    }
                }
            }
        }
    }
    selected?.let { entry ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text("Deleted transaction") },
            text = { Text("Type: ${entry.type.replace('_',' ')}\nParty: ${entry.party}\nDate: ${entry.date}\nAmount: ${rupees(entry.amount)}\nThis item will be permanently deleted after 30 days.") },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } })
    }
}

@Composable
private fun HomeScreen(db: HisabDatabase, modifier: Modifier, onNavigate: (Int, String) -> Unit) {
    val totals = db.dashboard()
    val products = db.getProducts()
    val entries = db.getEntries()
    LazyColumn(
        modifier = modifier.fillMaxSize().background(Color(0xFFF6F7F9)),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Namaste! 👋", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("Aaj ka business overview", color = Color.Gray)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Today’s sale", rupees(totals["todaySales"] ?: 0.0), Color(0xFFE8F5E9), Modifier.weight(1f))
                SummaryCard("Today’s purchase", rupees(totals["todayPurchases"] ?: 0.0), Color(0xFFE3F2FD), Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("To collect", rupees(totals["receivable"] ?: 0.0), Color(0xFFFFF3E0), Modifier.weight(1f), onClick = { onNavigate(3, "RECEIVE") })
                SummaryCard("To pay", rupees(totals["payable"] ?: 0.0), Color(0xFFFCE4EC), Modifier.weight(1f), onClick = { onNavigate(3, "PAY") })
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Products", products.size.toString(), Color.White, Modifier.weight(1f))
                SummaryCard("Low stock", products.count { it.stock <= it.lowStock }.toString(), Color.White, Modifier.weight(1f))
            }
        }
        item { Text("Recent activity", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        if (entries.isEmpty()) {
            item { EmptyCard("Abhi koi transaction nahi hai.") }
        } else {
            items(entries.take(5)) { EntryRow(it) }
        }
        item { Text("GST billing include nahi hai.", color = Color.Gray, fontSize = 12.sp) }
    }
}

@Composable
private fun SummaryCard(title: String, value: String, tint: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Card(modifier = modifier.then(if (onClick != null) Modifier.clickable { onClick() } else Modifier), colors = CardDefaults.cardColors(containerColor = tint), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = Color.DarkGray, fontSize = 12.sp)
            Spacer(Modifier.height(7.dp))
            Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TransactionsScreen(db: HisabDatabase, modifier: Modifier, onChanged: () -> Unit, onMessage: (String) -> Unit, onInvoice: (LedgerEntry) -> Unit) {
    var showForm by remember { mutableStateOf(false) }
    var formType by remember { mutableStateOf("SALE") }
    var entryToDelete by remember { mutableStateOf<LedgerEntry?>(null) }
    val entries = db.getEntries()
    Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).padding(16.dp)) {
        Text("Transactions", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Sales, purchases, returns aur payments", color = Color.Gray)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { formType = "SALE"; showForm = true }, modifier = Modifier.weight(1f)) { Text("＋ Sale") }
            OutlinedButton(onClick = { formType = "PURCHASE"; showForm = true }, modifier = Modifier.weight(1f)) { Text("＋ Purchase") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { formType = "SALE_RETURN"; showForm = true }, modifier = Modifier.weight(1f)) { Text("Sales return") }
            OutlinedButton(onClick = { formType = "PURCHASE_RETURN"; showForm = true }, modifier = Modifier.weight(1f)) { Text("Purchase return") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { formType = "PAYMENT_IN"; showForm = true }, modifier = Modifier.weight(1f)) { Text("＋ Receive") }
            OutlinedButton(onClick = { formType = "PAYMENT_OUT"; showForm = true }, modifier = Modifier.weight(1f)) { Text("− Pay") }
        }
        Spacer(Modifier.height(12.dp))
        Text("Recent entries", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        if (entries.isEmpty()) EmptyCard("Transactions yahan dikhengi.") else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(entries) { entry -> Column { EntryRow(entry); Row { TextButton(onClick = { onInvoice(entry) }) { Text("Save PDF receipt") }; TextButton(onClick = { entryToDelete = entry }) { Text("Delete") } } } } }
    }
    entryToDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete transaction?") },
            text = { Text("This entry will be removed. Related stock movement will be reversed.") },
            confirmButton = { TextButton(onClick = {
                runCatching { db.deleteEntry(entry.id) }
                    .onSuccess { entryToDelete = null; onChanged(); onMessage("Transaction deleted.") }
                    .onFailure { entryToDelete = null; onMessage(it.message ?: "Delete failed.") }
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { entryToDelete = null }) { Text("Cancel") } }
        )
    }
    if (showForm) TransactionDialog(db, formType, onDismiss = { showForm = false }, onSave = {
        showForm = false; onChanged(); onMessage("Transaction saved.")
    }, onError = onMessage)
}

@Composable
private fun TransactionDialog(db: HisabDatabase, type: String, initialParty: String? = null, onDismiss: () -> Unit, onSave: () -> Unit, onError: (String) -> Unit) {
    val products = db.getProducts()
    val parties = db.getParties().filter { p -> if (type == "SALE" || type == "PAYMENT_IN" || type == "SALE_RETURN") p.kind.equals("CUSTOMER", true) else p.kind.equals("SUPPLIER", true) }
    var selectedProductId by remember { mutableStateOf(products.firstOrNull()?.id ?: 0L) }
    var party by remember(initialParty) { mutableStateOf(initialParty ?: parties.firstOrNull()?.name ?: "") }
    var quantity by remember { mutableStateOf("1") }
    var rate by remember { mutableStateOf(products.firstOrNull()?.let { if (type == "PURCHASE" || type == "PURCHASE_RETURN") it.cost else it.price }?.toString() ?: "0") }
    var paid by remember { mutableStateOf("0") }
    var note by remember { mutableStateOf("") }
    var productMenu by remember { mutableStateOf(false) }
    var partyMenu by remember { mutableStateOf(false) }
    val invoiceLines = remember { mutableStateListOf<InvoiceLine>() }
    val selectedProduct = products.firstOrNull { it.id == selectedProductId }
    val isPayment = type == "PAYMENT_IN" || type == "PAYMENT_OUT"
    val title = when(type) {
        "SALE" -> "New sale invoice"; "PURCHASE" -> "New purchase invoice"; "SALE_RETURN" -> "Sales return"
        "PURCHASE_RETURN" -> "Purchase return"; "PAYMENT_IN" -> "Receive payment"; else -> "Make payment"
    }
    val invoiceTotal = invoiceLines.sumOf { it.quantity * it.rate }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (parties.isNotEmpty()) {
                    Box {
                        OutlinedButton(onClick = { partyMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(if (party.isBlank()) "Select party" else party) }
                        DropdownMenu(expanded = partyMenu, onDismissRequest = { partyMenu = false }) {
                            parties.forEach { p -> DropdownMenuItem(text = { Text("${p.name} (${p.kind})") }, onClick = { party = p.name; partyMenu = false }) }
                        }
                    }
                } else {
                    OutlinedTextField(value = party, onValueChange = { party = it }, label = { Text("Customer / supplier name") }, singleLine = true)
                }
                if (!isPayment) {
                    Text("Add invoice items", fontWeight = FontWeight.Bold)
                    if (products.isNotEmpty()) {
                        Box {
                            OutlinedButton(onClick = { productMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(selectedProduct?.let { "${it.name} · Stock ${it.stock}" } ?: "Select product")
                            }
                            DropdownMenu(expanded = productMenu, onDismissRequest = { productMenu = false }) {
                                products.forEach { p ->
                                    DropdownMenuItem(text = { Text("${p.name} · Stock ${p.stock}") }, onClick = {
                                        selectedProductId = p.id
                                        rate = (if (type == "PURCHASE" || type == "PURCHASE_RETURN") p.cost else p.price).toString()
                                        productMenu = false
                                    })
                                }
                            }
                        }
                    } else {
                        Text("Pehle Stock tab mein product add karein.", color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = quantity, onValueChange = { quantity = it }, label = { Text("Qty") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text("Rate (₹)") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val p = selectedProduct ?: error("Select a product first.")
                                val q = quantity.toDouble()
                                val r = rate.toDouble()
                                require(q > 0 && r >= 0) { "Quantity aur rate sahi enter karein." }
                                invoiceLines.add(InvoiceLine(p.id, p.name, q, r))
                                quantity = "1"
                            }.onFailure { onError(it.message ?: "Item add nahi hua.") }
                        },
                        enabled = selectedProduct != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("＋ Add item to invoice") }
                    if (invoiceLines.isNotEmpty()) {
                        Text("Invoice items", fontWeight = FontWeight.Bold)
                        invoiceLines.forEachIndexed { index, line ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF6F7F9))) {
                                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(line.productName, fontWeight = FontWeight.SemiBold)
                                        Text("${line.quantity} × ${rupees(line.rate)} = ${rupees(line.quantity * line.rate)}", fontSize = 12.sp, color = Color.Gray)
                                    }
                                    TextButton(onClick = { invoiceLines.removeAt(index) }) { Text("Remove") }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Invoice total", fontWeight = FontWeight.Bold)
                            Text(rupees(invoiceTotal), fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedTextField(value = paid, onValueChange = { paid = it }, label = { Text("Paid now (₹)") }, singleLine = true)
                } else {
                    OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text("Payment amount (₹)") }, singleLine = true)
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note (optional)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching {
                    if (isPayment) db.addPayment(type, party, rate.toDouble(), note)
                    else db.saveMultiTransaction(type, party, invoiceLines.toList(), paid.toDouble(), note)
                }.onSuccess { onSave() }.onFailure { onError(it.message ?: "Please check the entered values.") }
            }) { Text("Save invoice") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun StockScreen(db: HisabDatabase, modifier: Modifier, onChanged: () -> Unit, onMessage: (String) -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var adjustProduct by remember { mutableStateOf<Product?>(null) }
    var selectedProduct by remember { mutableStateOf<Product?>(null) }
    var editProduct by remember { mutableStateOf<Product?>(null) }
    var partySearch by remember { mutableStateOf("") }
    var productSearch by remember { mutableStateOf("") }
    var stockFilter by remember { mutableStateOf("ALL") }
    var refreshKey by remember { mutableIntStateOf(0) }
    val products = db.getProducts()
    if (selectedProduct == null) {
        Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).padding(16.dp)) {
            Text("Stock & products", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(productSearch, { productSearch = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search product name / category / SKU") }, leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, singleLine = true)
            Text("Filter products", color = Color.Gray, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = stockFilter == "ALL", onClick = { stockFilter = "ALL" }, label = { Text("All") })
                FilterChip(selected = stockFilter == "LOW", onClick = { stockFilter = "LOW" }, label = { Text("Low stock") })
                FilterChip(selected = stockFilter == "OUT", onClick = { stockFilter = "OUT" }, label = { Text("Out of stock") })
                IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, contentDescription = "Add item") }
            }
            val filteredProducts = products.filter { p ->
                (stockFilter == "ALL" || (stockFilter == "LOW" && p.stock > 0 && p.stock <= p.lowStock) || (stockFilter == "OUT" && p.stock <= 0)) &&
                (p.name.contains(productSearch, true) || p.category.contains(productSearch, true) || p.sku.contains(productSearch, true))
            }
            Text("${filteredProducts.size} / ${products.size} products", color = Color.Gray, fontSize = 11.sp)
            if (products.isEmpty()) {
                EmptyCard("Abhi koi product nahi hai. Neeche Add Product dabayein.")
                Spacer(Modifier.weight(1f))
            } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filteredProducts) { p ->
                    Card(modifier = Modifier.clickable { selectedProduct = p; partySearch = "" }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text("Qty: ${p.stock}", fontWeight = FontWeight.SemiBold, color = if (p.stock <= p.lowStock) Color(0xFFC62828) else Color(0xFF2E7D32))
                                IconButton(onClick = { adjustProduct = p }) { Icon(Icons.Default.Tune, contentDescription = "Adjust stock") }
                            }
                            Text("MRP ${rupees(p.mrp)}  ·  PP ${rupees(p.cost)}  ·  SP ${rupees(p.price)}", fontSize = 12.sp, color = Color.Gray)
                            Text("Category: ${p.category.ifBlank { "—" }}", fontSize = 11.sp, color = Color.Gray)
                        }
                    }
                }
            }
        }
    } else {
        val current = db.getProducts().firstOrNull { it.id == selectedProduct!!.id } ?: selectedProduct!!
        val movements = remember(current.id, partySearch, refreshKey) { db.productMovements(current.id, partySearch) }
        Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selectedProduct = null }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                Column(Modifier.weight(1f)) {
                    Text(current.name, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text(current.category.ifBlank { "Uncategorised" }, color = Color.Gray, fontSize = 12.sp)
                }
                IconButton(onClick = { editProduct = current }) { Icon(Icons.Default.Edit, contentDescription = "Edit item") }
                IconButton(onClick = { adjustProduct = current }) { Icon(Icons.Default.Tune, contentDescription = "Adjust stock") }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Current stock: ${current.stock}", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) { Text("MRP", color = Color.Gray, fontSize = 11.sp); Text(rupees(current.mrp), fontWeight = FontWeight.SemiBold) }
                        Column(Modifier.weight(1f)) { Text("Purchase (PP)", color = Color.Gray, fontSize = 11.sp); Text(rupees(current.cost), fontWeight = FontWeight.SemiBold) }
                        Column(Modifier.weight(1f)) { Text("Sale (SP)", color = Color.Gray, fontSize = 11.sp); Text(rupees(current.price), fontWeight = FontWeight.SemiBold) }
                    }
                    Text("SKU: ${current.sku.ifBlank { "—" }}  ·  Low stock alert: ${current.lowStock}", color = Color.Gray, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Recent bills / party history", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(partySearch, { partySearch = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search party") }, leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, singleLine = true)
            Spacer(Modifier.height(6.dp))
            if (movements.isEmpty()) EmptyCard("Is item ka koi bill record nahi mila.")
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(movements) { movement ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(movement.party.ifBlank { "No party" }, fontWeight = FontWeight.SemiBold)
                                Text("${movement.date} · ${movement.type.replace('_', ' ')}", color = Color.Gray, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Qty ${movement.quantity}", fontWeight = FontWeight.Medium)
                                Text("Rate ${rupees(movement.rate)}", color = Color.Gray, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    if (showAdd) AddProductDialog(onDismiss = { showAdd = false }, onSave = { name, sku, category, cost, price, mrp, stock, low ->
        runCatching { db.addProduct(name, sku, category, cost, price, mrp, stock, low) }
            .onSuccess { showAdd = false; onChanged(); onMessage("Product added.") }
            .onFailure { onMessage(it.message ?: "Could not add product.") }
    })
    editProduct?.let { p ->
        EditProductDialog(p, onDismiss = { editProduct = null }, onSave = { name, sku, category, cost, price, mrp, low ->
            runCatching { db.updateProduct(p.id, name, sku, category, cost, price, mrp, low) }
                .onSuccess { editProduct = null; selectedProduct = db.getProducts().firstOrNull { it.id == p.id }; onChanged(); onMessage("Product updated.") }
                .onFailure { onMessage(it.message ?: "Product update failed.") }
        })
    }
    adjustProduct?.let { p ->
        var delta by remember(p.id) { mutableStateOf("1") }
        var note by remember(p.id) { mutableStateOf("Manual stock adjustment") }
        AlertDialog(
            onDismissRequest = { adjustProduct = null },
            title = { Text("Adjust ${p.name}") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Current stock: ${p.stock}")
                OutlinedTextField(value = delta, onValueChange = { delta = it }, label = { Text("Change (+/-)") })
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reason") })
            } },
            confirmButton = { TextButton(onClick = {
                runCatching { db.adjustStock(p.id, delta.toDouble(), note) }
                    .onSuccess { adjustProduct = null; onChanged(); refreshKey++; if (selectedProduct?.id == p.id) selectedProduct = db.getProducts().firstOrNull { it.id == p.id }; onMessage("Stock updated.") }
                    .onFailure { onMessage(it.message ?: "Stock update failed.") }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { adjustProduct = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AddProductDialog(onDismiss: () -> Unit, onSave: (String,String,String,Double,Double,Double,Double,Double) -> Unit) {
    var name by remember { mutableStateOf("") }
    var sku by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("0") }
    var price by remember { mutableStateOf("0") }
    var mrp by remember { mutableStateOf("0") }
    var stock by remember { mutableStateOf("0") }
    var low by remember { mutableStateOf("0") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add product") },
        text = { Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Product name") }, singleLine = true)
            OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true)
            OutlinedTextField(cost, { cost = it }, label = { Text("Purchase rate / PP (₹)") }, singleLine = true)
            OutlinedTextField(price, { price = it }, label = { Text("Sale rate / SP (₹)") }, singleLine = true)
            OutlinedTextField(mrp, { mrp = it }, label = { Text("MRP (₹)") }, singleLine = true)
            OutlinedTextField(stock, { stock = it }, label = { Text("Opening stock") }, singleLine = true)
            OutlinedTextField(sku, { sku = it }, label = { Text("SKU / code (optional)") }, singleLine = true)
            OutlinedTextField(low, { low = it }, label = { Text("Low stock alert at") }, singleLine = true)
        } },
        confirmButton = { TextButton(onClick = { runCatching { onSave(name, sku, category, cost.toDouble(), price.toDouble(), mrp.toDouble(), stock.toDouble(), low.toDouble()) } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EditProductDialog(p: Product, onDismiss: () -> Unit, onSave: (String,String,String,Double,Double,Double,Double) -> Unit) {
    var name by remember(p.id) { mutableStateOf(p.name) }
    var sku by remember(p.id) { mutableStateOf(p.sku) }
    var category by remember(p.id) { mutableStateOf(p.category) }
    var cost by remember(p.id) { mutableStateOf(p.cost.toString()) }
    var price by remember(p.id) { mutableStateOf(p.price.toString()) }
    var mrp by remember(p.id) { mutableStateOf(p.mrp.toString()) }
    var low by remember(p.id) { mutableStateOf(p.lowStock.toString()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Edit product") },
        text = { Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Product name") })
            OutlinedTextField(category, { category = it }, label = { Text("Category") })
            OutlinedTextField(cost, { cost = it }, label = { Text("Purchase rate / PP") })
            OutlinedTextField(price, { price = it }, label = { Text("Sale rate / SP") })
            OutlinedTextField(mrp, { mrp = it }, label = { Text("MRP") })
            OutlinedTextField(sku, { sku = it }, label = { Text("SKU / code") })
            OutlinedTextField(low, { low = it }, label = { Text("Low stock alert at") })
        } },
        confirmButton = { TextButton(onClick = { runCatching { onSave(name, sku, category, cost.toDouble(), price.toDouble(), mrp.toDouble(), low.toDouble()) } }) { Text("Save changes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PartiesScreen(db: HisabDatabase, modifier: Modifier, initialDueFilter: String = "ALL", onChanged: () -> Unit, onMessage: (String) -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var partySearch by remember { mutableStateOf("") }
    var partyFilter by remember(initialDueFilter) { mutableStateOf(initialDueFilter) }
    var selectedParty by remember { mutableStateOf<Party?>(null) }
    var transactionToView by remember { mutableStateOf<LedgerEntry?>(null) }
    var transactionToDelete by remember { mutableStateOf<LedgerEntry?>(null) }
    var showTransactionForm by remember { mutableStateOf(false) }
    var newTransactionType by remember { mutableStateOf("SALE") }
    BackHandler(enabled = showAdd || transactionToDelete != null || showTransactionForm || transactionToView != null || selectedParty != null) {
        when {
            showAdd -> showAdd = false
            transactionToDelete != null -> transactionToDelete = null
            showTransactionForm -> showTransactionForm = false
            transactionToView != null -> transactionToView = null
            selectedParty != null -> selectedParty = null
        }
    }
    val parties = db.getParties()
    if (selectedParty == null) {
        Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).padding(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Customers & suppliers", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(partySearch, { partySearch = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search party name / phone") }, leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, singleLine = true)
                Text("Filter parties", color = Color.Gray, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = partyFilter == "ALL", onClick = { partyFilter = "ALL" }, label = { Text("All") })
                    FilterChip(selected = partyFilter == "CUSTOMER", onClick = { partyFilter = "CUSTOMER" }, label = { Text("Customers") })
                    FilterChip(selected = partyFilter == "SUPPLIER", onClick = { partyFilter = "SUPPLIER" }, label = { Text("Suppliers") })
                    FilterChip(selected = partyFilter == "RECEIVE", onClick = { partyFilter = "RECEIVE" }, label = { Text("To collect") })
                    FilterChip(selected = partyFilter == "PAY", onClick = { partyFilter = "PAY" }, label = { Text("To pay") })
                }
                val filteredParties = parties.filter { p ->
                    (partyFilter == "ALL" ||
                     (partyFilter == "CUSTOMER" && p.kind.equals("CUSTOMER", true)) ||
                     (partyFilter == "SUPPLIER" && p.kind.equals("SUPPLIER", true)) ||
                     (partyFilter == "RECEIVE" && p.kind.equals("CUSTOMER", true) && db.entriesForParty(p.name).sumOf { e -> when(e.type) { "SALE" -> e.amount-e.paid; "SALE_RETURN", "PAYMENT_IN" -> -e.amount; else -> 0.0 } } > 0) ||
                     (partyFilter == "PAY" && p.kind.equals("SUPPLIER", true) && db.entriesForParty(p.name).sumOf { e -> when(e.type) { "PURCHASE" -> e.amount-e.paid; "PURCHASE_RETURN", "PAYMENT_OUT" -> -e.amount; else -> 0.0 } } > 0)) &&
                    (p.name.contains(partySearch, true) || p.phone.contains(partySearch, true))
                }
                Text("${filteredParties.size} / ${parties.size} parties", color = Color.Gray, fontSize = 11.sp)
            }
            if (parties.isEmpty()) {
                EmptyCard("Customer ya supplier add karne ke liye neeche Add Party dabayein.")
                Spacer(Modifier.weight(1f))
            } else {
                val filteredParties = parties.filter { p ->
                    (partyFilter == "ALL" ||
                     (partyFilter == "CUSTOMER" && p.kind.equals("CUSTOMER", true)) ||
                     (partyFilter == "SUPPLIER" && p.kind.equals("SUPPLIER", true)) ||
                     (partyFilter == "RECEIVE" && p.kind.equals("CUSTOMER", true) && db.entriesForParty(p.name).sumOf { e -> when(e.type) { "SALE" -> e.amount-e.paid; "SALE_RETURN", "PAYMENT_IN" -> -e.amount; else -> 0.0 } } > 0) ||
                     (partyFilter == "PAY" && p.kind.equals("SUPPLIER", true) && db.entriesForParty(p.name).sumOf { e -> when(e.type) { "PURCHASE" -> e.amount-e.paid; "PURCHASE_RETURN", "PAYMENT_OUT" -> -e.amount; else -> 0.0 } } > 0)) &&
                    (p.name.contains(partySearch, true) || p.phone.contains(partySearch, true))
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filteredParties) { p ->
                    Card(modifier = Modifier.clickable { selectedParty = p }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(p.name, fontWeight = FontWeight.Bold)
                            Text("${p.kind}  ·  ${p.phone.ifBlank { "Phone not added" }}", color = Color.Gray, fontSize = 13.sp)
                            val due = db.entriesForParty(p.name).sumOf { e -> when(e.type) {
                                "SALE" -> e.amount - e.paid; "SALE_RETURN", "PAYMENT_IN" -> -e.amount
                                "PURCHASE" -> -(e.amount - e.paid); "PURCHASE_RETURN", "PAYMENT_OUT" -> e.amount
                                else -> 0.0
                            } }
                            Text(if (due >= 0) "To collect: ${rupees(due)}" else "To pay: ${rupees(-due)}", color = if (due >= 0) Color(0xFF2E7D32) else Color(0xFFC62828), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) { Text("＋ Add New Party") }
        }
    } else {
        val party = selectedParty!!
        val statement = db.entriesForParty(party.name)
        val balance = statement.sumOf { row ->
            when (row.type) {
                "SALE" -> row.amount - row.paid
                "SALE_RETURN", "PAYMENT_IN" -> -row.amount
                "PURCHASE" -> -(row.amount - row.paid)
                "PURCHASE_RETURN", "PAYMENT_OUT" -> row.amount
                else -> 0.0
            }
        }
        val isCustomer = party.kind.equals("CUSTOMER", true)
        Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selectedParty = null }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                Column(Modifier.weight(1f)) {
                    Text(party.name, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("${party.kind} · ${party.phone.ifBlank { "Phone not added" }}", color = Color.Gray, fontSize = 12.sp)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(if (balance >= 0) "Total outstanding · Aapko lena hai" else "Total outstanding · Aapko dena hai", color = Color.Gray, fontSize = 12.sp)
                    Text(rupees(kotlin.math.abs(balance)), fontSize = 25.sp, fontWeight = FontWeight.Bold, color = if (balance >= 0) Color(0xFF2E7D32) else Color(0xFFC62828))
                    Text("${statement.size} transactions", color = Color.Gray, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { newTransactionType = if (isCustomer) "SALE" else "PURCHASE"; showTransactionForm = true }, modifier = Modifier.weight(1f)) {
                    Text(if (isCustomer) "＋ Sale" else "＋ Purchase")
                }
                OutlinedButton(onClick = { newTransactionType = if (isCustomer) "PAYMENT_IN" else "PAYMENT_OUT"; showTransactionForm = true }, modifier = Modifier.weight(1f)) {
                    Text(if (isCustomer) "＋ Payment in" else "＋ Payment out")
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Transaction history", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Date", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text("Type", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text("Amount", color = Color.Gray, fontSize = 11.sp)
            }
            if (statement.isEmpty()) EmptyCard("Is party ka abhi koi transaction nahi hai.")
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(statement) { row ->
                    Card(modifier = Modifier.clickable { transactionToView = row }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(row.date, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text(when(row.type) {
                                "SALE" -> "Sale invoice"; "PURCHASE" -> "Purchase invoice"
                                "PAYMENT_IN" -> "Payment in"; "PAYMENT_OUT" -> "Payment out"
                                "SALE_RETURN" -> "Sales return"; "PURCHASE_RETURN" -> "Purchase return"
                                else -> row.type.replace('_', ' ')
                            }, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text(rupees(row.amount), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var kind by remember { mutableStateOf("CUSTOMER") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add customer / supplier") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone (optional)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = kind == "CUSTOMER", onClick = { kind = "CUSTOMER" }, label = { Text("Customer") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(selected = kind == "SUPPLIER", onClick = { kind = "SUPPLIER" }, label = { Text("Supplier") })
                }
            } },
            confirmButton = { TextButton(onClick = {
                runCatching { db.addParty(name, phone, kind) }
                    .onSuccess { showAdd = false; onChanged(); onMessage("Party added.") }
                    .onFailure { onMessage(it.message ?: "Could not add party.") }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
    transactionToView?.let { entry ->
        val isInvoice = entry.type in listOf("SALE", "PURCHASE", "SALE_RETURN", "PURCHASE_RETURN")
        var editMode by remember(entry.id) { mutableStateOf(false) }
        var amount by remember(entry.id) { mutableStateOf(entry.amount.toString()) }
        var paid by remember(entry.id) { mutableStateOf(entry.paid.toString()) }
        var note by remember(entry.id) { mutableStateOf(entry.note) }
        val invoiceLines = remember(entry.id) { mutableStateListOf<InvoiceLine>().apply { addAll(db.getInvoiceLines(entry.id)) } }
        val products = db.getProducts()
        var showProductPicker by remember(entry.id) { mutableStateOf(false) }
        val invoiceTotal = invoiceLines.sumOf { it.quantity * it.rate }
        AlertDialog(
            onDismissRequest = { transactionToView = null },
            title = { Text(if (editMode) "Edit transaction" else "Transaction details") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Type: ${entry.type.replace('_', ' ')}")
                    Text("Date: ${entry.date}")
                    Text("Party: ${entry.party}")
                    if (isInvoice) {
                        Text("Invoice items", fontWeight = FontWeight.Bold)
                        if (invoiceLines.isEmpty()) Text(entry.itemsSummary.ifBlank { "No item details stored." }, color = Color.Gray)
                        invoiceLines.forEachIndexed { index, line ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF6F7F9))) {
                                Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(line.productName, fontWeight = FontWeight.SemiBold)
                                    if (editMode) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            var qtyText by remember(entry.id, index) { mutableStateOf(line.quantity.toString()) }
                                            var rateText by remember(entry.id, index) { mutableStateOf(line.rate.toString()) }
                                            OutlinedTextField(qtyText, { qtyText = it; it.toDoubleOrNull()?.let { q -> invoiceLines[index] = invoiceLines[index].copy(quantity = q) } }, label = { Text("Qty") }, modifier = Modifier.weight(1f), singleLine = true)
                                            OutlinedTextField(rateText, { rateText = it; it.toDoubleOrNull()?.let { rateValue -> invoiceLines[index] = invoiceLines[index].copy(rate = rateValue) } }, label = { Text("Rate ₹") }, modifier = Modifier.weight(1f), singleLine = true)
                                        }
                                        TextButton(onClick = { invoiceLines.removeAt(index) }) { Text("Remove item") }
                                    } else {
                                        Text("${line.quantity} × ${rupees(line.rate)} = ${rupees(line.quantity * line.rate)}", fontSize = 12.sp, color = Color.Gray)
                                    }
                                }
                            }
                        }
                        if (editMode) {
                            Box {
                                OutlinedButton(onClick = { showProductPicker = true }, modifier = Modifier.fillMaxWidth()) { Text("＋ Add product") }
                                DropdownMenu(expanded = showProductPicker, onDismissRequest = { showProductPicker = false }) {
                                    products.forEach { product ->
                                        DropdownMenuItem(text = { Text("${product.name} · Stock ${product.stock}") }, onClick = {
                                            invoiceLines.add(InvoiceLine(product.id, product.name, 1.0, if (entry.type == "PURCHASE" || entry.type == "PURCHASE_RETURN") product.cost else product.price))
                                            showProductPicker = false
                                        })
                                    }
                                }
                            }
                            Text("Updated invoice total: ${rupees(invoiceTotal)}", fontWeight = FontWeight.Bold)
                        }
                    }
                    if (editMode) {
                        if (!isInvoice) OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₹)") }, singleLine = true)
                        if (entry.type != "PAYMENT_IN" && entry.type != "PAYMENT_OUT") {
                            OutlinedTextField(paid, { paid = it }, label = { Text("Paid (₹)") }, singleLine = true)
                        }
                        OutlinedTextField(note, { note = it }, label = { Text("Note") })
                    } else {
                        Text("Amount: ${rupees(entry.amount)}", fontWeight = FontWeight.Bold)
                        Text("Paid: ${rupees(entry.paid)}")
                        Text("Balance: ${rupees(entry.amount - entry.paid)}")
                        if (entry.note.isNotBlank()) Text("Note: ${entry.note}")
                    }
                }
            },
            confirmButton = {
                if (editMode) TextButton(onClick = {
                    runCatching {
                        if (isInvoice) db.updateMultiTransaction(entry.id, invoiceLines.toList(), paid.toDouble(), note)
                        else db.updateEntryDetails(entry.id, amount.toDouble(), paid.toDouble(), note)
                    }.onSuccess { transactionToView = null; onChanged(); onMessage("Transaction updated.") }
                        .onFailure { onMessage(it.message ?: "Update failed.") }
                }) { Text("Save changes") }
                else TextButton(onClick = { editMode = true }) { Text("Edit") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { transactionToDelete = entry; transactionToView = null }) { Text("Delete", color = Color.Red) }
                    TextButton(onClick = { transactionToView = null }) { Text("Close") }
                }
            }
        )
    }
    transactionToDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { transactionToDelete = null },
            title = { Text("Delete transaction?") },
            text = { Text("Is transaction ko delete karne par linked stock movement reverse ho jayega.") },
            confirmButton = { TextButton(onClick = {
                runCatching { db.deleteEntry(entry.id) }
                    .onSuccess { transactionToDelete = null; onChanged(); onMessage("Transaction deleted.") }
                    .onFailure { transactionToDelete = null; onMessage(it.message ?: "Delete failed.") }
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { transactionToDelete = null }) { Text("Cancel") } }
        )
    }
    if (showTransactionForm) {
        TransactionDialog(db, newTransactionType, initialParty = selectedParty?.name, onDismiss = { showTransactionForm = false }, onSave = {
            showTransactionForm = false; onChanged(); onMessage("Transaction saved.")
        }, onError = onMessage)
    }
}

@Composable
private fun ReportsScreen(db: HisabDatabase, modifier: Modifier, onExport: () -> Unit, onBackup: () -> Unit, onRestore: () -> Unit, signedInEmail: String?, onGoogleSignIn: () -> Unit, onGoogleSignOut: () -> Unit, onDriveBackup: () -> Unit, onDriveRestore: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showBusinessSettings by remember { mutableStateOf(false) }
    val profile = context.getSharedPreferences("business_profile", 0)
    var businessName by remember { mutableStateOf(profile.getString("name", "") ?: "") }
    var businessPhone by remember { mutableStateOf(profile.getString("phone", "") ?: "") }
    var businessAddress by remember { mutableStateOf(profile.getString("address", "") ?: "") }
    val totals = db.dashboard()
    val entries = db.getEntries()
    Column(modifier.fillMaxSize().background(Color(0xFFF6F7F9)).verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Business reports", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Overview of recorded transactions", color = Color.Gray)
        Spacer(Modifier.height(10.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Google account", fontWeight = FontWeight.Bold)
                if (signedInEmail.isNullOrBlank()) {
                    Text("Sign in to connect your Gmail account. Cloud backup setup is separate.", color = Color.Gray, fontSize = 12.sp)
                    OutlinedButton(onClick = onGoogleSignIn, modifier = Modifier.fillMaxWidth()) { Text("Continue with Google") }
                } else {
                    Text(signedInEmail, color = Color.Gray)
                    Button(onClick = onDriveBackup, modifier = Modifier.fillMaxWidth()) { Text("Back up to Google Drive") }
                    OutlinedButton(onClick = onDriveRestore, modifier = Modifier.fillMaxWidth()) { Text("Restore latest Drive backup") }
                    TextButton(onClick = onGoogleSignOut) { Text("Sign out") }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SummaryCard("Sales total", rupees(totals["sales"] ?: 0.0), Color(0xFFE8F5E9), Modifier.fillMaxWidth())
        SummaryCard("Purchase total", rupees(totals["purchases"] ?: 0.0), Color(0xFFE3F2FD), Modifier.fillMaxWidth())
        SummaryCard("Customer balance (approx.)", rupees(totals["receivable"] ?: 0.0), Color(0xFFFFF3E0), Modifier.fillMaxWidth())
        SummaryCard("Supplier balance (approx.)", rupees(totals["payable"] ?: 0.0), Color(0xFFFCE4EC), Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { showBusinessSettings = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Store, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Business profile / invoice details")
        }
        Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.FileDownload, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Export transactions as CSV")
        }
        OutlinedButton(onClick = onBackup, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.CloudUpload, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Backup data (save to Google Drive)")
        }
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.CloudDownload, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Restore backup from Drive / phone")
        }
        Spacer(Modifier.height(12.dp))
        Text("Recent transactions: ${entries.size}", fontWeight = FontWeight.Bold)
        Text("Balances are calculated from entries recorded in this app. Verify opening balances before using for accounting.", fontSize = 12.sp, color = Color.Gray)
    }
    if (showBusinessSettings) {
        AlertDialog(
            onDismissRequest = { showBusinessSettings = false },
            title = { Text("Business profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(businessName, { businessName = it }, label = { Text("Business name") }, singleLine = true)
                    OutlinedTextField(businessPhone, { businessPhone = it }, label = { Text("Phone") }, singleLine = true)
                    OutlinedTextField(businessAddress, { businessAddress = it }, label = { Text("Address") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    profile.edit().putString("name", businessName).putString("phone", businessPhone).putString("address", businessAddress).apply()
                    showBusinessSettings = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBusinessSettings = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EntryRow(entry: LedgerEntry) {
    val title = when(entry.type) {
        "SALE" -> "Sale"; "PURCHASE" -> "Purchase"; "SALE_RETURN" -> "Sales return"
        "PURCHASE_RETURN" -> "Purchase return"; "PAYMENT_IN" -> "Payment received"
        "PAYMENT_OUT" -> "Payment made"; else -> entry.type
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text("${entry.party.ifBlank { "Walk-in / no party" }} · ${entry.date}", fontSize = 11.sp, color = Color.Gray)
                if (entry.itemsSummary.isNotBlank()) Text(entry.itemsSummary, fontSize = 11.sp, color = Color.DarkGray)
                if (entry.note.isNotBlank()) Text(entry.note, fontSize = 11.sp, color = Color.Gray)
            }
            Text(rupees(entry.amount), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EmptyCard(text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(text, color = Color.Gray)
        }
    }
}
