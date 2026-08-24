const fs = require('fs');
let content = fs.readFileSync('./index.html', 'utf8');

const searchCode = `.leaflet-marker-icon { transition: transform 1.5s ease-out !important; }`;
const replaceCode = `.leaflet-marker-icon.vehicle-moving { transition: transform 2s linear !important; }
        .leaflet-marker-icon.playback-marker { transition: transform 0.8s linear !important; }
        .leaflet-marker-icon { transition: transform 1s ease-out; }`;

if (content.includes(searchCode)) {
    content = content.replace(searchCode, replaceCode);
    
    // Also we need to add the 'playback-marker' class to the playback marker
    const playbackSearch = `const icon = L.divIcon({
                    html: \`<div class="w-8 h-8 rounded-full bg-rose-500 border-2 border-white flex items-center justify-center text-white text-xs font-bold shadow-lg animate-bounce"><i class="fa-solid fa-car"></i></div>\`,
                    iconSize: [32, 32],
                    iconAnchor: [16, 16]
                });`;
    const playbackReplace = `const icon = L.divIcon({
                    className: 'playback-marker',
                    html: \`<div class="w-8 h-8 rounded-full bg-rose-500 border-2 border-white flex items-center justify-center text-white text-xs font-bold shadow-lg"><i class="fa-solid fa-car"></i></div>\`,
                    iconSize: [32, 32],
                    iconAnchor: [16, 16]
                });`;
                
    content = content.replace(playbackSearch, playbackReplace);

    fs.writeFileSync('./index.html', content);
    console.log("Patched successfully");
} else {
    console.log("Not found");
}
