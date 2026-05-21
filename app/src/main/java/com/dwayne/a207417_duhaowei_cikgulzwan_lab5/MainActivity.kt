package com.dwayne.a207417_duhaowei_cikgulzwan_lab5

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ==========================================
// 1. Room 数据库组件 (Lab 5 核心)
// ==========================================

@Entity(tableName = "water_records")
data class WaterRecord(
    @PrimaryKey(autoGenerate = true) val id: Int = 0, // 那个 KT-73255 警告就是针对这行的，完全不用管它
    val amount: Int,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface WaterDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRecord(record: WaterRecord)

    @Query("SELECT * FROM water_records ORDER BY timestamp DESC")
    fun getAllRecords(): Flow<List<WaterRecord>>

    @Delete
    suspend fun deleteRecord(record: WaterRecord)
}

@Database(entities = [WaterRecord::class], version = 1, exportSchema = false)
abstract class HealthDatabase : RoomDatabase() {
    abstract fun waterDao(): WaterDao

    companion object {
        @Volatile
        private var Instance: HealthDatabase? = null

        fun getDatabase(context: android.content.Context): HealthDatabase {
            return Instance ?: synchronized(this) {
                Room.databaseBuilder(
                    context.applicationContext,
                    HealthDatabase::class.java,
                    "health_database"
                )
                    .fallbackToDestructiveMigration()
                    .build().also { Instance = it }
            }
        }
    }
}

class HealthRepository(private val waterDao: WaterDao) {
    val allRecords: Flow<List<WaterRecord>> = waterDao.getAllRecords()

    suspend fun insert(record: WaterRecord) {
        waterDao.insertRecord(record)
    }

    suspend fun delete(record: WaterRecord) {
        waterDao.deleteRecord(record)
    }
}

// ==========================================
// 2. 主题与状态配置
// ==========================================

val PrimaryBlue = Color(0xFF005B96)
val SecondaryBlue = Color(0xFF5B92E5)
val BackgroundGray = Color(0xFFF8F9FA)

private val AppColorScheme = lightColorScheme(
    primary = PrimaryBlue,
    secondary = SecondaryBlue,
    background = BackgroundGray,
    surfaceVariant = Color.White
)

// ==========================================
// 3. ViewModel 状态管理
// ==========================================

class HealthViewModel(private val repository: HealthRepository) : ViewModel() {

    val waterRecords: StateFlow<List<WaterRecord>> = repository.allRecords
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun addWater(amount: Int) {
        viewModelScope.launch {
            repository.insert(WaterRecord(amount = amount))
        }
    }

    fun deleteWaterRecord(record: WaterRecord) {
        viewModelScope.launch {
            repository.delete(record)
        }
    }
}

class HealthViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(HealthViewModel::class.java)) {
            val database = HealthDatabase.getDatabase(application)
            val repository = HealthRepository(database.waterDao())
            @Suppress("UNCHECKED_CAST")
            return HealthViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

// ==========================================
// 4. 主活动与导航架构
// ==========================================

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = AppColorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val context = LocalContext.current

                    // 👇 这里就是修复 "Cannot infer type" 报错的核心，加入了 <HealthViewModel>
                    val viewModel = viewModel<HealthViewModel>(
                        factory = HealthViewModelFactory(context.applicationContext as Application)
                    )

                    HealthApp(viewModel)
                }
            }
        }
    }
}

enum class HealthScreen { Dashboard, AddWater, Summary }

@Composable
fun HealthApp(viewModel: HealthViewModel) {
    val navController = rememberNavController()
    val waterRecords by viewModel.waterRecords.collectAsState()

    val totalWater = waterRecords.sumOf { it.amount }

    NavHost(navController = navController, startDestination = HealthScreen.Dashboard.name) {
        composable(route = HealthScreen.Dashboard.name) {
            DashboardScreen(
                totalWater = totalWater,
                records = waterRecords,
                onDeleteRecord = { viewModel.deleteWaterRecord(it) },
                onNavigateToAddWater = { navController.navigate(HealthScreen.AddWater.name) },
                onNavigateToSummary = { navController.navigate(HealthScreen.Summary.name) }
            )
        }
        composable(route = HealthScreen.AddWater.name) {
            AddWaterScreen(
                onAddWater = { amount ->
                    viewModel.addWater(amount)
                    navController.popBackStack()
                },
                onCancel = { navController.popBackStack() }
            )
        }
        composable(route = HealthScreen.Summary.name) {
            SummaryScreen(totalWater = totalWater, onBack = { navController.popBackStack() })
        }
    }
}

// ==========================================
// 5. 各个屏幕组件 (Screens)
// ==========================================

@Composable
fun DashboardScreen(
    totalWater: Int,
    records: List<WaterRecord>,
    onDeleteRecord: (WaterRecord) -> Unit,
    onNavigateToAddWater: () -> Unit,
    onNavigateToSummary: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Text("Dwayne's Health", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("Matric: A207417 | Room Database Active", color = Color.Gray, fontSize = 14.sp)
        }

        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
                    Icon(Icons.Default.Opacity, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Total Logged: $totalWater ml", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Button(onClick = onNavigateToAddWater, modifier = Modifier.fillMaxWidth()) {
                    Text("Record Water Intake")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text("Recent Logs", fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(records) { record ->
                val dateStr = SimpleDateFormat("HH:mm, MMM dd", Locale.getDefault()).format(Date(record.timestamp))
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Row(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("+ ${record.amount} ml", fontWeight = FontWeight.Bold, color = PrimaryBlue)
                            Text(dateStr, fontSize = 12.sp, color = Color.Gray)
                        }
                        IconButton(onClick = { onDeleteRecord(record) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.Gray)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedButton(onClick = onNavigateToSummary, modifier = Modifier.fillMaxWidth()) {
            Text("View Full Summary")
        }
    }
}

@Composable
fun AddWaterScreen(onAddWater: (Int) -> Unit, onCancel: () -> Unit) {
    var waterInput by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Log Hydration", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(24.dp))
        OutlinedTextField(
            value = waterInput, onValueChange = { waterInput = it },
            label = { Text("Enter water amount (ml)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = {
                val amount = waterInput.toIntOrNull() ?: 0
                if (amount > 0) onAddWater(amount)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save to Database")
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryScreen(totalWater: Int, onBack: () -> Unit) {
    val waterGoal = 2000
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Health Summary") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } })
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).padding(24.dp).fillMaxSize()) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Hydration Status", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text("Total Intake: $totalWater ml")
                    Text("Daily Goal: $waterGoal ml")
                    val remaining = maxOf(0, waterGoal - totalWater)
                    Text("Remaining: $remaining ml", color = if (remaining == 0) Color.Green else Color.Red)
                }
            }
        }
    }
}