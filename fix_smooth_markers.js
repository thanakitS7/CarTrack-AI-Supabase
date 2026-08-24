const fs = require('fs');
let content = fs.readFileSync('./index.html', 'utf8');

const oldMarkerCode = `                if (vehicleMarkers[v.vehicle_id]) {
                    vehicleMarkers[v.vehicle_id].setLatLng([v.latitude, v.longitude]);
                    vehicleMarkers[v.vehicle_id].setIcon(customIcon);
                } else {
                    const marker = L.marker([v.latitude, v.longitude], { icon: customIcon }).addTo(map);
                    marker.bindPopup(\`
                        <div class="text-slate-900 font-sans p-1">
                            <strong class="text-sm text-sky-600 font-bold">\${v.vehicle_name || v.vehicle_id}</strong><br>
                            <span class="text-xs text-slate-600">ทะเบียน: \${v.license_plate || '-'}</span><br>
                            <span class="text-xs font-semibold text-emerald-600">ความเร็ว: \${v.speed_kmh || 0} km/h</span><br>
                            <span class="text-[11px] text-slate-500">คนขับ: \${v.driver_name || '-'}</span><br>
                            <span class="text-[11px] text-indigo-600">สถานที่: \${placeName}</span>
                        </div>
                    \`);
                    marker.on('click', () => {
                        selectVehicle(v.vehicle_id);
                    });
                    vehicleMarkers[v.vehicle_id] = marker;
                }`;

const newMarkerCode = `                const popupHtml = \`
                    <div class="text-slate-900 font-sans p-1">
                        <strong class="text-sm text-sky-600 font-bold">\${v.vehicle_name || v.vehicle_id}</strong><br>
                        <span class="text-xs text-slate-600">ทะเบียน: \${v.license_plate || '-'}</span><br>
                        <span class="text-xs font-semibold text-emerald-600">ความเร็ว: \${v.speed_kmh || 0} km/h</span><br>
                        <span class="text-[11px] text-slate-500">คนขับ: \${v.driver_name || '-'}</span><br>
                        <span class="text-[11px] text-indigo-600">สถานที่: \${placeName}</span>
                    </div>
                \`;
                if (vehicleMarkers[v.vehicle_id]) {
                    const marker = vehicleMarkers[v.vehicle_id];
                    marker.setLatLng([v.latitude, v.longitude]);
                    if (marker.options.icon.options.html !== customIcon.options.html) {
                        marker.setIcon(customIcon);
                    }
                    if (marker.getPopup()) {
                        marker.setPopupContent(popupHtml);
                    }
                } else {
                    const marker = L.marker([v.latitude, v.longitude], { icon: customIcon }).addTo(map);
                    marker.bindPopup(popupHtml);
                    marker.on('click', () => {
                        selectVehicle(v.vehicle_id);
                    });
                    vehicleMarkers[v.vehicle_id] = marker;
                }`;

if (content.includes(oldMarkerCode)) {
    content = content.replace(oldMarkerCode, newMarkerCode);
    fs.writeFileSync('./index.html', content);
    console.log("Patched successfully");
} else {
    console.log("Not found");
}
