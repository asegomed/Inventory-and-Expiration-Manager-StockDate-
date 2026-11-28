(() => {
    function initializeUserManagement(form) {
        const usersUrl = "/api/admin/users";
        const rows = document.querySelector("#user-rows");
        const emptyState = document.querySelector("#users-empty");
        const title = document.querySelector("#user-form-title");
        const submitButton = document.querySelector("#user-submit");
        const cancelButton = document.querySelector("#cancel-edit");
        const activeField = document.querySelector("#active-field");
        const passwordField = form.elements.password;
        let users = [];
        let editingUserId = null;

        function renderUsers() {
            rows.innerHTML = users.map(user => `
                <tr>
                    <td>${escapeHtml(user.username)}</td>
                    <td>${escapeHtml(user.fullName)}</td>
                    <td>${user.role === "ADMIN" ? "Admin" : "Volunteer"}</td>
                    <td>${user.active ? "Active" : "Inactive"}</td>
                    <td><button class="button button-secondary" type="button" data-edit-user="${user.id}">Edit</button></td>
                </tr>`).join("");
            emptyState.hidden = users.length > 0;
        }

        async function loadUsers() {
            try {
                const response = await fetch(usersUrl);
                if (!response.ok) {
                    throw new Error("Could not load user accounts.");
                }
                users = await response.json();
                renderUsers();
            } catch (error) {
                showNotice(error.message, true);
            }
        }

        function resetForm() {
            editingUserId = null;
            form.reset();
            form.elements.username.disabled = false;
            passwordField.required = true;
            activeField.hidden = true;
            title.textContent = "Add a user";
            submitButton.textContent = "Create user";
            cancelButton.hidden = true;
            document.querySelector("#password-label").textContent = "Password";
            document.querySelector("#password-hint").textContent = "Use at least 8 characters.";
        }

        function editUser(user) {
            editingUserId = user.id;
            form.elements.username.value = user.username;
            form.elements.username.disabled = true;
            form.elements.fullName.value = user.fullName;
            form.elements.role.value = user.role;
            form.elements.active.checked = user.active;
            passwordField.value = "";
            passwordField.required = false;
            activeField.hidden = false;
            title.textContent = `Edit ${user.username}`;
            submitButton.textContent = "Save changes";
            cancelButton.hidden = false;
            document.querySelector("#password-label").textContent = "New password (optional)";
            document.querySelector("#password-hint").textContent = "Leave blank to keep the current password.";
            form.elements.fullName.focus();
        }

        rows.addEventListener("click", event => {
            const button = event.target.closest("[data-edit-user]");
            if (!button) {
                return;
            }
            const user = users.find(item => item.id === Number(button.dataset.editUser));
            if (user) {
                editUser(user);
            }
        });

        cancelButton.addEventListener("click", resetForm);
        form.addEventListener("submit", async event => {
            event.preventDefault();
            hideNotice();
            if (!form.reportValidity()) {
                return;
            }
            const payload = {
                fullName: form.elements.fullName.value.trim(),
                role: form.elements.role.value
            };
            if (editingUserId === null) {
                payload.username = form.elements.username.value.trim();
                payload.password = passwordField.value;
            } else {
                payload.active = form.elements.active.checked;
                if (passwordField.value) {
                    payload.password = passwordField.value;
                }
            }

            try {
                const editing = editingUserId !== null;
                const response = await fetchWithCsrf(editing ? `${usersUrl}/${editingUserId}` : usersUrl, {
                    method: editing ? "PUT" : "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify(payload)
                });
                const result = await response.json();
                if (!response.ok) {
                    throw new Error(result.message || "Could not save this user.");
                }
                showNotice(editing ? "User updated." : "User created.");
                resetForm();
                await loadUsers();
            } catch (error) {
                showNotice(error.message || "Could not save this user.", true);
            }
        });

        resetForm();
        loadUsers();
    }

    function initializeMonthlyReports(form) {
        const monthInput = document.querySelector("#report-month");
        const yearInput = document.querySelector("#report-year");
        const reportResults = document.querySelector("#report-results");
        const reportEmpty = document.querySelector("#report-empty");
        const reportCsv = document.querySelector("#report-csv");
        const reportChart = document.querySelector("#report-chart");

        function renderReport(report) {
            reportEmpty.hidden = report.movementCount !== 0;
            reportResults.hidden = report.movementCount === 0;
            reportCsv.hidden = false;
            reportCsv.href = `/api/admin/reports/monthly.csv?month=${encodeURIComponent(report.month)}`;

            if (report.movementCount === 0) {
                return;
            }

            document.querySelector("#report-entries").textContent = report.entries;
            document.querySelector("#report-dispatched").textContent = report.dispatched;
            document.querySelector("#report-discarded").textContent = report.discarded;
            document.querySelector("#report-waste-rate").textContent = report.wasteRatePercent === null
                ? "N/A"
                : `${report.wasteRatePercent.toFixed(2)}%`;

            const rows = [
                ["Received", report.entries],
                ["Dispatched", report.dispatched],
                ["Discarded", report.discarded],
                ["Adjustments", report.adjustments]
            ];
            const maximum = Math.max(1, ...rows.map(([, total]) => total));
            reportChart.setAttribute("aria-label", `Monthly movement totals for ${report.month}`);
            reportChart.innerHTML = rows.map(([label, total]) => `
                <div class="report-chart-row">
                    <span>${label}</span>
                    <div class="report-chart-track" aria-hidden="true">
                        <div class="report-chart-bar" style="width: ${total / maximum * 100}%"></div>
                    </div>
                    <span class="report-chart-value">${total} units</span>
                </div>`).join("");
        }

        form.addEventListener("submit", async event => {
            event.preventDefault();
            hideNotice();
            if (!form.reportValidity()) {
                return;
            }
            reportResults.hidden = true;
            reportEmpty.hidden = true;
            reportCsv.hidden = true;

            try {
                const month = `${yearInput.value}-${monthInput.value}`;
                const query = new URLSearchParams({ month });
                const response = await fetch(`/api/admin/reports/monthly?${query}`);
                const report = await response.json();
                if (!response.ok) {
                    throw new Error(report.message || "Could not generate the monthly report.");
                }
                renderReport(report);
            } catch (error) {
                showNotice(error.message || "Could not generate the monthly report.", true);
            }
        });

        const now = new Date();
        monthInput.value = String(now.getMonth() + 1).padStart(2, "0");
        yearInput.value = String(now.getFullYear());
    }

    const userForm = document.querySelector("#user-form");
    const reportForm = document.querySelector("#report-form");
    if (userForm) {
        initializeUserManagement(userForm);
    }
    if (reportForm) {
        initializeMonthlyReports(reportForm);
    }
})();
