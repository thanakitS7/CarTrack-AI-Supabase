const fs = require('fs');

['index.html', 'web/index.html', 'docs/index.html'].forEach(filePath => {
    if (!fs.existsSync(filePath)) return;
    let content = fs.readFileSync(filePath, 'utf8');

    // 1. Add the "Hide Offline" checkbox
    const targetHtml = `<div class="flex items-center justify-between text-xs text-slate-400 px-1 pt-2 border-t border-slate-700/60">
                    <label class="flex items-center space-x-1.5 cursor-pointer text-slate-300 hover:text-white select-none">
                        <input type="checkbox" id="groupByProvinceToggle" onchange="toggleGroupByProvince(this.checked)" class="rounded bg-slate-900 border-slate-700 text-sky-500 focus:ring-sky-500 w-3.5 h-3.5">
                        <span class="text-[11px] font-medium"><i class="fa-solid fa-folder-tree text-sky-400 mr-1"></i>จัดกลุ่มตามที่ทำการ</span>
                    </label>
                    <span id="groupCountBadge" class="hidden text-[10px] text-sky-400 bg-sky-950 px-1.5 py-0.5 rounded border border-sky-800 font-mono">0 กลุ่ม</span>
                </div>`;
                
    const replacementHtml = `<div class="flex items-center justify-between text-xs text-slate-400 px-1 pt-2 border-t border-slate-700/60">
                    <label class="flex items-center space-x-1.5 cursor-pointer text-slate-300 hover:text-white select-none">
                        <input type="checkbox" id="groupByProvinceToggle" onchange="toggleGroupByProvince(this.checked)" class="rounded bg-slate-900 border-slate-700 text-sky-500 focus:ring-sky-500 w-3.5 h-3.5">
                        <span class="text-[11px] font-medium"><i class="fa-solid fa-folder-tree text-sky-400 mr-1"></i>จัดกลุ่ม</span>
                    </label>
                    <label class="flex items-center space-x-1.5 cursor-pointer text-slate-300 hover:text-white select-none">
                        <input type="checkbox" id="hideOfflineToggle" checked onchange="filterVehicles()" class="rounded bg-slate-900 border-slate-700 text-rose-500 focus:ring-rose-500 w-3.5 h-3.5">
                        <span class="text-[11px] font-medium"><i class="fa-solid fa-eye-slash text-rose-400 mr-1"></i>ซ่อนออฟไลน์</span>
                    </label>
                    <span id="groupCountBadge" class="hidden text-[10px] text-sky-400 bg-sky-950 px-1.5 py-0.5 rounded border border-sky-800 font-mono">0 กลุ่ม</span>
                </div>`;

    content = content.replace(targetHtml, replacementHtml);

    // 2. Modify updateUI to use this checkbox
    const oldUpdateUI = `if (statusFilter !== "ALL") {
                filtered = filtered.filter(v => getVehicleStatus(v) === statusFilter);
            }`;
            
    const newUpdateUI = `if (statusFilter !== "ALL") {
                filtered = filtered.filter(v => getVehicleStatus(v) === statusFilter);
            } else {
                const hideOffline = document.getElementById("hideOfflineToggle") ? document.getElementById("hideOfflineToggle").checked : true;
                if (hideOffline) {
                    filtered = filtered.filter(v => getVehicleStatus(v) !== "OFFLINE");
                }
            }`;

    content = content.replace(oldUpdateUI, newUpdateUI);
    
    // 3. Make sure map markers also respect the hiding
    const oldMarkerLogic = `filtered.forEach(v => {
                const isGroupedByProvince = document.getElementById("groupByProvinceToggle")?.checked;
                // Add marker to map only if not grouped or if it's normal`;
                
    // Let's not modify the marker loop directly if it iterates over `filtered`. `filtered` already excludes offline if hideOffline is true. 
    // Wait, let's check how map markers are placed. `filtered.forEach` is used for listEl.innerHTML, but for markers it's `updateUI` which places `vehiclesMap`? No, let's grep how `vehicleMarkers` are updated.

    fs.writeFileSync(filePath, content);
    console.log("Patched " + filePath);
});
