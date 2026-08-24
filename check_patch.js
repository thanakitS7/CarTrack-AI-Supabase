const fs = require('fs');
let content = fs.readFileSync('./index.html', 'utf8');

if (content.includes('playback-marker')) {
    console.log("Found playback-marker, meaning patch succeeded");
} else {
    console.log("Patch failed. Let's do it with replace string precisely.");
    
    // The previous replace failed probably due to exact spacing
    content = content.replace(
        '.leaflet-marker-icon { transition: transform 1.5s ease-out !important; }',
        '.leaflet-marker-icon.vehicle-moving { transition: transform 2s linear !important; }\n        .leaflet-marker-icon.playback-marker { transition: transform 0.8s linear !important; }\n        .leaflet-marker-icon { transition: transform 1s ease-out; }'
    );
    
    // Remove animate-bounce so the movement looks smooth without jumping up and down
    content = content.replace(
        '<div class="w-8 h-8 rounded-full bg-rose-500 border-2 border-white flex items-center justify-center text-white text-xs font-bold shadow-lg animate-bounce">',
        '<div class="w-8 h-8 rounded-full bg-rose-500 border-2 border-white flex items-center justify-center text-white text-xs font-bold shadow-lg">'
    );
    
    content = content.replace(
        'iconSize: [32, 32],',
        'className: "playback-marker",\n                    iconSize: [32, 32],'
    );

    fs.writeFileSync('./index.html', content);
    console.log("Forced patch.");
}
