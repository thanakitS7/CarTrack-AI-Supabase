const fs = require('fs');

['index.html', 'web/index.html', 'docs/index.html'].forEach(filePath => {
    if (!fs.existsSync(filePath)) return;
    let content = fs.readFileSync(filePath, 'utf8');

    const oldModalStartRegex = /<div id="loginModal"[\s\S]*?<!-- Modal Content Body -->\s*<div class="p-5 space-y-4">\s*<!-- Username & Password Login Form -->\s*<form onsubmit="handleFormLogin\(event\)"[^>]*>/;
    
    // Let's replace the whole loginModal string
    const startIdx = content.indexOf('<div id="loginModal"');
    if (startIdx === -1) return;
    
    const endStr = '<!-- User Accounts Management Modal for Super Admin -->';
    const endIdx = content.indexOf(endStr);
    
    if (endIdx === -1) return;

    const newLoginModal = `<div id="loginModal" class="hidden fixed inset-0 bg-slate-950/90 backdrop-blur-md z-[70] flex items-center justify-center p-4">
        <div class="bg-slate-900 border border-slate-700/50 w-full max-w-sm rounded-3xl flex flex-col shadow-[0_0_50px_-12px_rgba(2,132,199,0.3)] overflow-hidden relative">
            <!-- Background Glow -->
            <div class="absolute top-0 inset-x-0 h-32 bg-gradient-to-b from-sky-600/20 to-transparent pointer-events-none"></div>
            
            <button onclick="closeLoginModal()" class="absolute top-4 right-4 text-slate-400 hover:text-white bg-slate-800/50 hover:bg-slate-700 rounded-full w-8 h-8 flex items-center justify-center transition z-10">
                <i class="fa-solid fa-xmark"></i>
            </button>

            <!-- Header -->
            <div class="px-8 pt-10 pb-6 text-center relative z-10">
                <div class="w-16 h-16 rounded-2xl bg-gradient-to-br from-sky-500 to-indigo-600 text-white flex items-center justify-center font-bold text-3xl mx-auto mb-4 shadow-lg shadow-sky-500/30">
                    <i class="fa-solid fa-truck-fast"></i>
                </div>
                <h3 class="font-bold text-white text-xl mb-1 tracking-wide">CarTrack REG4</h3>
                <p class="text-xs text-slate-400 font-medium">เข้าสู่ระบบเพื่อจัดการข้อมูลยานพาหนะ</p>
            </div>

            <!-- Form -->
            <form onsubmit="handleFormLogin(event)" class="px-8 pb-10 space-y-5 relative z-10">
                <div class="space-y-4">
                    <div>
                        <label class="text-[10px] uppercase tracking-wider text-slate-400 font-bold mb-1.5 block">Username</label>
                        <div class="relative">
                            <div class="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none">
                                <i class="fa-solid fa-user text-slate-500 text-sm"></i>
                            </div>
                            <input type="text" id="loginUsernameInput" placeholder="รหัสพื้นที่ / ชื่อผู้ใช้" required class="w-full bg-slate-950/50 border border-slate-700/80 rounded-xl pl-10 pr-4 py-3 text-sm text-white placeholder-slate-600 focus:outline-none focus:border-sky-500 focus:ring-1 focus:ring-sky-500 transition font-medium">
                        </div>
                    </div>
                    <div>
                        <label class="text-[10px] uppercase tracking-wider text-slate-400 font-bold mb-1.5 block">Password</label>
                        <div class="relative">
                            <div class="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none">
                                <i class="fa-solid fa-lock text-slate-500 text-sm"></i>
                            </div>
                            <input type="password" id="loginPasswordInput" placeholder="รหัสผ่าน" required class="w-full bg-slate-950/50 border border-slate-700/80 rounded-xl pl-10 pr-4 py-3 text-sm text-white placeholder-slate-600 focus:outline-none focus:border-sky-500 focus:ring-1 focus:ring-sky-500 transition font-mono">
                        </div>
                    </div>
                </div>
                
                <div id="loginErrorMsg" class="hidden text-xs bg-rose-500/10 border border-rose-500/20 text-rose-400 px-4 py-3 rounded-xl font-medium flex items-center justify-center space-x-2">
                    <i class="fa-solid fa-circle-exclamation"></i>
                    <span id="loginErrorText">รหัสผ่านไม่ถูกต้อง!</span>
                </div>

                <button type="submit" class="w-full bg-gradient-to-r from-sky-600 to-sky-500 hover:from-sky-500 hover:to-sky-400 active:scale-[0.98] text-white py-3.5 rounded-xl text-sm font-bold transition-all flex items-center justify-center space-x-2 shadow-lg shadow-sky-600/25">
                    <span>SIGN IN</span>
                    <i class="fa-solid fa-arrow-right-to-bracket text-xs"></i>
                </button>
            </form>
        </div>
    </div>

    `;
    
    content = content.substring(0, startIdx) + newLoginModal + content.substring(endIdx);
    fs.writeFileSync(filePath, content);
    console.log("Redesigned login in " + filePath);
});
