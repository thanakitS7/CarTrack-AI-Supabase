const fs = require('fs');
let content = fs.readFileSync('./index.html', 'utf8');

const searchIcon = `                const customIcon = L.divIcon({
                    html: iconHtml,
                    className: '',
                    iconSize: [36, 36],
                    iconAnchor: [18, 18]
                });`;
const replaceIcon = `                const customIcon = L.divIcon({
                    html: iconHtml,
                    className: \`\${st === "MOVING" ? "vehicle-moving" : ""}\`,
                    iconSize: [36, 36],
                    iconAnchor: [18, 18]
                });`;

if (content.includes(searchIcon)) {
    content = content.replace(searchIcon, replaceIcon);
    fs.writeFileSync('./index.html', content);
    console.log("Patched className successfully");
} else {
    console.log("Not found");
}
