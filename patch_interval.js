const fs = require('fs');

let content = fs.readFileSync('./app/src/main/java/com/example/ui/TrackingViewModel.kt', 'utf8');

const search1 = `                // Sync whenever trip is active, or if moving (>3 km/h), or every 10 seconds while app is active
                val shouldSync = _isTripActive.value || speedKmh > 3 || (now - lastSyncTimeMs > 10000L)
                if (shouldSync && (now - lastSyncTimeMs > 3000L)) {`;

const replace1 = `                // Sync whenever trip is active, or if moving (>3 km/h), or every 30 seconds while app is active
                val shouldSync = _isTripActive.value || speedKmh > 3 || (now - lastSyncTimeMs > 30000L)
                if (shouldSync && (now - lastSyncTimeMs > 8000L)) {`;

const search2 = `                kotlinx.coroutines.delay(4000L) // Auto sync every 4 seconds`;
const replace2 = `                kotlinx.coroutines.delay(8000L) // Auto sync every 8 seconds`;

let success = true;

if (content.includes(search1)) {
    content = content.replace(search1, replace1);
    console.log("Replaced block 1");
} else {
    console.log("Could not find block 1");
    success = false;
}

if (content.includes(search2)) {
    content = content.replace(search2, replace2);
    console.log("Replaced block 2");
} else {
    console.log("Could not find block 2");
    success = false;
}

if (success) {
    fs.writeFileSync('./app/src/main/java/com/example/ui/TrackingViewModel.kt', content);
    console.log("Patched successfully");
}
