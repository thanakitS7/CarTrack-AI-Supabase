const fs = require('fs');

['index.html', 'web/index.html', 'docs/index.html'].forEach(filePath => {
    if (!fs.existsSync(filePath)) return;
    let content = fs.readFileSync(filePath, 'utf8');

    content = content.replace(/<title>CarTrack AI/g, '<title>CarTrack REG4');
    content = content.replace(/<h1 class="font-bold text-lg leading-none text-white tracking-wide">CarTrack AI/g, '<h1 class="font-bold text-lg leading-none text-white tracking-wide">CarTrack REG4');
    
    // Also change anywhere "CarTrack AI" is found
    content = content.replace(/CarTrack AI/g, 'CarTrack REG4');

    fs.writeFileSync(filePath, content);
    console.log("Renamed in " + filePath);
});
