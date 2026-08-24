const fs = require('fs');

['index.html', 'web/index.html', 'docs/index.html'].forEach(filePath => {
    if (!fs.existsSync(filePath)) return;
    let content = fs.readFileSync(filePath, 'utf8');

    const oldMarkerLoop = `            // Update Leaflet Map Markers
            vehicles.forEach(v => {
                if (!v.latitude || !v.longitude) return;`;

    const newMarkerLoop = `            // Update Leaflet Map Markers
            const currentFilteredIds = new Set(filtered.map(v => v.vehicle_id));
            
            // Remove markers for vehicles that are not in the filtered list
            for (const vid in vehicleMarkers) {
                if (!currentFilteredIds.has(vid)) {
                    map.removeLayer(vehicleMarkers[vid]);
                    delete vehicleMarkers[vid];
                }
            }

            filtered.forEach(v => {
                if (!v.latitude || !v.longitude) return;`;

    if (content.includes(oldMarkerLoop)) {
        content = content.replace(oldMarkerLoop, newMarkerLoop);
        fs.writeFileSync(filePath, content);
        console.log("Fixed markers in " + filePath);
    } else {
        console.log("Not found in " + filePath);
    }
});
