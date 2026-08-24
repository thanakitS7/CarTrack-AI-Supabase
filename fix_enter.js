const fs = require('fs');

['index.html', 'web/index.html', 'docs/index.html'].forEach(filePath => {
    if (!fs.existsSync(filePath)) return;
    let content = fs.readFileSync(filePath, 'utf8');

    content = content.replace(
        'id="loginPasswordInput"',
        'id="loginPasswordInput" onkeydown="if(event.key === \'Enter\'){ event.preventDefault(); handleFormLogin(); }"'
    );
    // Remove the requirement for `event` parameter in handleFormLogin or make sure we pass it if it needs `preventDefault`.
    // We can just call handleFormLogin(new Event('submit')).

    content = content.replace(
        `id="loginPasswordInput" onkeydown="if(event.key === 'Enter'){ event.preventDefault(); handleFormLogin(); }"`,
        `id="loginPasswordInput" onkeydown="if(event.key === 'Enter'){ event.preventDefault(); handleFormLogin(event); }"`
    );

    fs.writeFileSync(filePath, content);
    console.log("Fixed enter key in " + filePath);
});
