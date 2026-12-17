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
    let response = await fetch(url, { ...options, headers });

    // The CSRF token can become stale after a server restart or session change.
    if (response.status === 403 && ["POST", "PUT", "DELETE"].includes((options.method || "GET").toUpperCase())) {
        await loadCsrfToken();
        const refreshedToken = document.querySelector('input[name="_csrf"]')?.value;
        if (refreshedToken) {
            headers.set("X-XSRF-TOKEN", refreshedToken);
            response = await fetch(url, { ...options, headers });
        }
    }
    return response;
}

async function readJsonResponse(response) {
    const contentType = response.headers.get("content-type") || "";
    if (response.redirected || response.url?.includes("/index.html") || response.status === 401) {
        throw new Error("Your session has expired. Refresh the page and log in again.");
    }

    const text = await response.text();
    const trimmed = text.trim().toLowerCase();
    if (!contentType.includes("application/json") &&
        (trimmed.startsWith("<!doctype html") || trimmed.startsWith("<html"))) {
        throw new Error(response.status === 403
            ? "The security session expired. Refresh the page and try again."
            : `The server returned an unexpected response (${response.status}).`);
    }

    try {
        return text ? JSON.parse(text) : {};
    } catch (_error) {
        throw new Error("The server returned invalid JSON. Please try again.");
    }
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
