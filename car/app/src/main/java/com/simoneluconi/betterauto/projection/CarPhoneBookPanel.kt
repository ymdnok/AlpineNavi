package com.simoneluconi.betterauto.projection

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.phone.Contact
import com.simoneluconi.betterauto.phone.PhoneBook
import com.simoneluconi.betterauto.phone.PhoneNumber
import com.simoneluconi.betterauto.settings.NameOrder

private val PhonePanel = Color(0xFF202428)
private val PhoneLine = Color(0xFF687078)
private val PhoneAccent = Color(0xFFFFB23F)
private val PhoneWhite = Color(0xFFF4F5F6)

/** ALPICar-native contact list. Uses the existing contacts provider and Bluetooth call backend. */
@Composable
fun CarPhoneBookPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED)
    }
    var contacts by remember { mutableStateOf(emptyList<Contact>()) }
    var selected by remember { mutableStateOf<Contact?>(null) }
    var numbers by remember { mutableStateOf(emptyList<PhoneNumber>()) }
    var pendingNumber by remember { mutableStateOf<String?>(null) }

    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val number = pendingNumber
        pendingNumber = null
        if (granted && number != null) Calls.place(context, number)
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            contacts = PhoneBook.contacts(context, NameOrder.FIRST_LAST)
            if (selected != null) selected = contacts.firstOrNull { it.id == selected?.id }
        }
    }
    LaunchedEffect(selected?.id, hasPermission) {
        numbers = if (hasPermission && selected != null) PhoneBook.numbers(context, selected!!.id) else emptyList()
    }

    Row(modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().background(PhonePanel, RoundedCornerShape(4.dp))
                .border(1.dp, PhoneLine, RoundedCornerShape(4.dp)).padding(12.dp)
        ) {
            PhonePanelText("連絡先一覧  ${contacts.size}", 19.sp, PhoneWhite, FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            if (!hasPermission) {
                PhonePanelText("連絡先へのアクセスを許可してください", 17.sp, PhoneWhite)
                Spacer(Modifier.height(12.dp))
                PhonePanelButton("連絡先を許可する") { contactsPermission.launch(Manifest.permission.READ_CONTACTS) }
            } else if (contacts.isEmpty()) {
                PhonePanelText("電話番号が登録された連絡先はありません", 16.sp, Color.LightGray)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(contacts, key = { it.id }) { contact ->
                        val active = selected?.id == contact.id
                        Row(
                            Modifier.fillMaxWidth().height(54.dp)
                                .background(if (active) Color(0xFF49351D) else Color(0xFF171A1D), RoundedCornerShape(3.dp))
                                .border(1.dp, if (active) PhoneAccent else PhoneLine, RoundedCornerShape(3.dp))
                                .clickable { selected = contact }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhonePanelText(contact.name, 17.sp, PhoneWhite, FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().background(Color(0xFF171A1D), RoundedCornerShape(4.dp))
                .border(1.dp, PhoneLine, RoundedCornerShape(4.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PhonePanelText(selected?.name ?: "連絡先を選択してください", 23.sp, PhoneWhite, FontWeight.Bold, maxLines = 2)
            if (selected?.company?.isNotBlank() == true) PhonePanelText(selected!!.company!!, 16.sp, Color.LightGray)
            if (selected != null) {
                if (numbers.isEmpty()) {
                    PhonePanelText("電話番号がありません", 16.sp, Color.LightGray)
                } else {
                    PhonePanelText("電話番号", 17.sp, Color.LightGray, FontWeight.Bold)
                    numbers.forEach { phone ->
                        Column(
                            Modifier.fillMaxWidth().background(PhonePanel, RoundedCornerShape(4.dp))
                                .border(1.dp, PhoneLine, RoundedCornerShape(4.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PhonePanelText(phone.label, 14.sp, Color.LightGray)
                            PhonePanelText(phone.number, 20.sp, PhoneWhite, FontWeight.Bold)
                            PhonePanelButton("発信") {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                                    Calls.place(context, phone.number)
                                } else {
                                    pendingNumber = phone.number
                                    callPermission.launch(Manifest.permission.CALL_PHONE)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhonePanelButton(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).background(Color(0xFF3A4147), RoundedCornerShape(3.dp))
            .border(1.dp, PhoneAccent, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        PhonePanelText(label, 17.sp, PhoneWhite, FontWeight.Bold)
    }
}

@Composable
private fun PhonePanelText(
    value: String,
    size: androidx.compose.ui.unit.TextUnit,
    color: Color,
    weight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE
) {
    BasicText(value, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontSize = size, fontWeight = weight))
}
