// Helpers shared by main.js (dashboard) and app.js (products page).

const statusLabels = {
    EXPIRED: "Expired",
    RED: "Expiring soon",
    YELLOW: "Upcoming",
    GREEN: "In date"
};

function showNotice(message, isError = false) {
    const notice = document.querySelector("#notice");
    notice.textContent = message;
    notice.classList.toggle("error", isError);
    notice.hidden = false;
}

function hideNotice() {
    const notice = document.querySelector("#notice");
    notice.hidden = true;
    notice.classList.remove("error");
}

function formatDate(value) {
    return new Intl.DateTimeFormat("en-US", {
        day: "numeric",
        month: "short",
        year: "numeric"
    }).format(new Date(`${value}T00:00:00`));
}

function escapeHtml(value) {
    return String(value).replace(/[&<>"']/g, character => ({
        "&": "&amp;",
        "<": "&lt;",
        ">": "&gt;",
        "\"": "&quot;",
        "'": "&#39;"
    })[character]);
}

function statusMarkup(batch) {
    const status = statusLabels[batch.status] ? batch.status : "GREEN";
    return `<span class="status-badge status-${status.toLowerCase()}">${statusLabels[status]}</span>`;
}

async function loadCsrfToken() {
    const response = await fetch("/api/auth/csrf");
    if (!response.ok) {
        throw new Error("Could not prepare the secure session.");
    }
    const csrf = await response.json();
    document.querySelectorAll('input[name="_csrf"]').forEach(input => {
        input.value = csrf.token;
    });
    document.querySelectorAll('form[action="/logout"] button').forEach(button => {
        button.disabled = false;
    });
}

async function fetchWithCsrf(url, options = {}) {
    let token = document.querySelector('input[name="_csrf"]')?.value;
    if (!token) {
        await loadCsrfToken();
        token = document.querySelector('input[name="_csrf"]')?.value;
    }
    if (!token) {
        throw new Error("Could not prepare the secure request.");
    }
    const headers = new Headers(options.headers || {});
    headers.set("X-XSRF-TOKEN", token);
    return fetch(url, { ...options, headers });
}

loadCsrfToken().catch(error => {
    const logoutButton = document.querySelector('form[action="/logout"] button');
    if (logoutButton) {
        logoutButton.disabled = true;
        showNotice(error.message, true);
    }
});

fetch("/api/auth/me")
    .then(response => response.ok && response.headers.get("content-type")?.includes("application/json")
        ? response.json()
        : null)
    .then(user => {
        if (!user) {
            return;
        }
        const links = [
            { label: "Dashboard", href: "/main.html" },
            { label: "Products", href: "/products.html" },
            { label: "Dispatch", href: "/dispatch.html" },
            { label: "History", href: "/movements.html" }
        ];
        if (user.role === "ADMIN") {
            links.push(
                { label: "Users", href: "/admin/users.html" },
                { label: "Reports", href: "/admin/reports.html" },
                { label: "Discard", href: "/admin/discards.html" }
            );
        }

        document.querySelectorAll(".topbar-actions").forEach(navigation => {
            const logoutForm = navigation.querySelector('form[action="/logout"]');
            navigation.querySelectorAll("a").forEach(link => link.remove());
            links.forEach(({ label, href }) => {
                const link = document.createElement("a");
                link.className = "button button-primary topbar-action";
                link.href = href;
                link.textContent = label;
                if (window.location.pathname === href) {
                    link.setAttribute("aria-current", "page");
                }
                navigation.insertBefore(link, logoutForm);
            });
        });
    })
    .catch(error => console.error("Could not check the current user's role.", error));

document.querySelectorAll('form[action="/logout"]').forEach(form => {
    form.addEventListener("submit", event => {
        if (!window.confirm("Are you sure you want to log out?")) {
            event.preventDefault();
        }
    });
});
