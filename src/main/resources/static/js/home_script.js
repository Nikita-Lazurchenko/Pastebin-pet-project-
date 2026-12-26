document.addEventListener("DOMContentLoaded", () => {
    const body = document.querySelector("body"),
        nav = document.querySelector("nav"),
        modeToggle = document.querySelector(".dark-light"),
        sidebarOpen = document.querySelector(".sidebarOpen"),
        siderbarClose = document.querySelector(".siderbarClose");

    let getMode = localStorage.getItem("mode");
    if (getMode && getMode === "dark-mode") {
        body.classList.add("dark");
        modeToggle.classList.add("active");
    }

    modeToggle.addEventListener("click", () => {
        modeToggle.classList.toggle("active");
        body.classList.toggle("dark");

        if (!body.classList.contains("dark")) {
            localStorage.setItem("mode", "light-mode");
        } else {
            localStorage.setItem("mode", "dark-mode");
        }
    });

    if (sidebarOpen) {
        sidebarOpen.addEventListener("click", () => {
            nav.classList.add("active");
        });
    }

    if (siderbarClose) {
        siderbarClose.addEventListener("click", () => {
            nav.classList.remove("active");
        });
    }


    body.addEventListener("click", e => {
        let clickedElm = e.target;
        if (!clickedElm.closest(".menu") && !clickedElm.closest(".sidebarOpen")) {
            nav.classList.remove("active");
        }
    });

    const copyButton = document.getElementById("copyPasteBtn");
    const pasteArea = document.querySelector(".paste-view .paste-area");
    if (copyButton && pasteArea) {
        const copyLabel = copyButton.querySelector("span");
        copyButton.addEventListener("click", async () => {
            let copied = false;
            try {
                if (navigator.clipboard && window.isSecureContext) {
                    await navigator.clipboard.writeText(pasteArea.value);
                    copied = true;
                }
            } catch (e) {
                copied = false;
            }

            if (!copied) {
                try {
                    pasteArea.focus();
                    pasteArea.select();
                    copied = document.execCommand("copy");
                } catch (e) {
                    copied = false;
                }
            }

            if (copyLabel) {
                copyLabel.textContent = copied ? "Copied!" : "Copy failed";
                window.setTimeout(() => {
                    copyLabel.textContent = "Copy";
                }, 1500);
            }
        });
    }
});
