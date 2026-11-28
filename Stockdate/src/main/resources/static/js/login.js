const form = document.querySelector("#login-form");
const submitButton = document.querySelector("#login-submit");
const errorNotice = document.querySelector("#login-error");
const logoutNotice = document.querySelector("#login-logout");
const passwordInput = form.elements.password;
const params = new URLSearchParams(window.location.search);

if (params.has("deactivated")) {
    errorNotice.textContent = "This account is deactivated. Contact your coordinator.";
    errorNotice.hidden = false;
    passwordInput.value = "";
} else if (params.has("error")) {
    errorNotice.textContent = "Invalid username or password.";
    errorNotice.hidden = false;
    passwordInput.value = "";
}

if (params.has("logout")) {
    logoutNotice.hidden = false;
}

if (params.has("expired")) {
    errorNotice.textContent = "Your session has expired, please sign in again.";
    errorNotice.hidden = false;
}

async function prepareLogin() {
    try {
        const response = await fetch("/api/auth/csrf");
        if (!response.ok) {
            throw new Error("Could not prepare the secure login form.");
        }
        const csrf = await response.json();
        form.elements._csrf.value = csrf.token;
        submitButton.disabled = false;
    } catch (error) {
        errorNotice.textContent = error.message;
        errorNotice.hidden = false;
    }
}

prepareLogin();
