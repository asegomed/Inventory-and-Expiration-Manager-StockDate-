const API_URL = "/api/inventory";
let batches = [];
let editingBatchId = null;
let inventoryRequestId = 0;
let searchTimer = null;

const elements = {
    inventoryRows: document.querySelector("#inventory-rows"),
    inventorySearch: document.querySelector("#inventory-search"),
    inventoryCategory: document.querySelector("#inventory-category"),
    inventoryStatus: document.querySelector("#inventory-status"),
    inventoryCount: document.querySelector("#inventory-count"),
    inventoryEmpty: document.querySelector("#inventory-empty"),
    inventoryEmptyTitle: document.querySelector("#inventory-empty-title"),
    inventoryEmptyCopy: document.querySelector("#inventory-empty-copy"),
    clearInventoryFilters: document.querySelector("#clear-inventory-filters"),
    form: document.querySelector("#batch-form"),
    expirationDate: document.querySelector("#expiration-date"),
    expirationDateType: document.querySelector('[name="expirationDateType"]'),
    formTitle: document.querySelector("#batch-form-title"),
    formSubmit: document.querySelector("#batch-form-submit"),
    categorySelect: document.querySelector("#batch-form [name='categoryId']"),
    newCategoryField: document.querySelector("#new-category-field"),
    deactivateDialog: document.querySelector("#deactivate-dialog")
};

function renderInventory() {
    const hasFilters = elements.inventorySearch.value.trim() !== ""
        || elements.inventoryCategory.value !== ""
        || elements.inventoryStatus.value !== "";
    elements.inventoryCount.textContent = `${batches.length} ${
        batches.length === 1 ? "batch" : "batches"
    }`;
    elements.inventoryEmpty.hidden = batches.length > 0;
    elements.inventoryRows.closest(".table-wrap").hidden = batches.length === 0;
    elements.clearInventoryFilters.hidden = !hasFilters;

    if (batches.length === 0 && !hasFilters) {
        elements.inventoryEmptyTitle.textContent = "No batches yet";
        elements.inventoryEmptyCopy.textContent = "Add your first batch to see it here.";
        elements.clearInventoryFilters.hidden = true;
        elements.inventoryEmpty.querySelector("[data-open-register]").hidden = false;
    } else {
        elements.inventoryEmptyTitle.textContent = "No inventory records match the search criteria.";
        elements.inventoryEmptyCopy.textContent = "Try changing or clearing the search and filters.";
        elements.inventoryEmpty.querySelector("[data-open-register]").hidden = true;
    }

    elements.inventoryRows.innerHTML = batches.map(batch => `
        <tr>
            <td>${escapeHtml(batch.productName)}</td>
            <td>${escapeHtml(batch.category)}</td>
            <td>${batch.quantity}</td>
            <td>${escapeHtml(batch.storageLocation)}</td>
            <td>${formatDate(batch.expirationDate)}</td>
            <td>${statusMarkup(batch)}</td>
            <td>${batch.active ? "Yes" : "No"}</td>
            <td>
                <button class="button button-secondary edit-batch" type="button" data-edit-id="${escapeHtml(batch.id)}">Edit</button>
                <button class="button button-secondary" type="button" data-deactivate-id="${escapeHtml(batch.id)}">Deactivate</button>
            </td>
        </tr>`).join("");
}

function showView(viewName) {
    const showForm = viewName === "register";
    document.querySelector("#inventory-view").hidden = showForm;
    document.querySelector("#register-view").hidden = !showForm;
    hideNotice();

    if (showForm) {
        if (editingBatchId === null) {
            elements.formTitle.textContent = "Add a batch";
            elements.formSubmit.textContent = "Save batch";
        }
        updateExpirationDateMinimum();
        elements.form.elements.productName.focus();
    }
}

function localTodayValue() {
    const today = new Date();
    return [
        today.getFullYear(),
        String(today.getMonth() + 1).padStart(2, "0"),
        String(today.getDate()).padStart(2, "0")
    ].join("-");
}

function updateExpirationDateMinimum() {
    if (elements.expirationDateType.value === "USE_BY") {
        elements.expirationDate.min = localTodayValue();
    } else {
        elements.expirationDate.removeAttribute("min");
    }
}

function editBatch(batchId) {
    const batch = batches.find(item => item.id === batchId);
    if (!batch) {
        showNotice("Could not find that batch. Refresh the products and try again.", true);
        return;
    }

    editingBatchId = batch.id;
    elements.form.elements.productName.value = batch.productName;
    elements.categorySelect.value = batch.categoryId;
    elements.newCategoryField.hidden = true;
    elements.form.elements.newCategoryName.required = false;
    elements.form.elements.quantity.value = batch.quantity;
    elements.form.elements.storageLocation.value = batch.storageLocation;
    elements.form.elements.expirationDate.value = batch.expirationDate;
    elements.form.elements.expirationDateType.value = batch.expirationDateType;
    elements.formTitle.textContent = "Edit batch";
    elements.formSubmit.textContent = "Save changes";
    showView("register");
}

async function loadBatches() {
    const requestId = ++inventoryRequestId;
    const params = new URLSearchParams();
    const keyword = elements.inventorySearch.value.trim();
    if (keyword) {
        params.set("q", keyword);
    }
    if (elements.inventoryCategory.value) {
        params.set("categoryId", elements.inventoryCategory.value);
    }
    if (elements.inventoryStatus.value) {
        params.set("status", elements.inventoryStatus.value);
    }

    try {
        const response = await fetch(`${API_URL}?${params}`);
        if (!response.ok) {
            throw new Error("Could not load inventory.");
        }
        const result = await readJsonResponse(response);
        if (requestId !== inventoryRequestId) {
            return false;
        }
        batches = result;
        renderInventory();
        return true;
    } catch (error) {
        if (requestId !== inventoryRequestId) {
            return false;
        }
        showNotice(`${error.message} Make sure StockDate is running, then try refreshing.`, true);
        return false;
    }
}

document.querySelectorAll("[data-open-register]").forEach(button => {
    button.addEventListener("click", () => {
        editingBatchId = null;
        elements.form.reset();
        showView("register");
    });
});

elements.inventorySearch.addEventListener("input", () => {
    window.clearTimeout(searchTimer);
    searchTimer = window.setTimeout(loadBatches, 250);
});
elements.inventoryCategory.addEventListener("change", loadBatches);
elements.inventoryStatus.addEventListener("change", loadBatches);
elements.clearInventoryFilters.addEventListener("click", () => {
    elements.inventorySearch.value = "";
    elements.inventoryCategory.value = "";
    elements.inventoryStatus.value = "";
    loadBatches();
});
elements.expirationDateType.addEventListener("change", updateExpirationDateMinimum);

elements.inventoryRows.addEventListener("click", event => {
    const deactivateButton = event.target.closest("[data-deactivate-id]");
    if (deactivateButton) {
        deactivateBatch(deactivateButton.dataset.deactivateId);
        return;
    }
    const editButton = event.target.closest("[data-edit-id]");
    if (editButton) {
        editBatch(editButton.dataset.editId);
    }
});

async function deactivateBatch(batchId) {
    elements.deactivateDialog.returnValue = "";
    elements.deactivateDialog.showModal();
    await new Promise(resolve => {
        elements.deactivateDialog.addEventListener("close", resolve, { once: true });
    });
    if (elements.deactivateDialog.returnValue !== "confirm") {
        return;
    }
    try {
        const response = await fetchWithCsrf(`${API_URL}/${batchId}`, { method: "DELETE" });
        if (!response.ok) {
            const result = await readJsonResponse(response);
            throw new Error(result.message || "Could not deactivate the batch.");
        }
        if (!await loadBatches()) {
            showNotice("Batch deactivated, but the inventory could not be refreshed.", true);
            return;
        }
        showNotice("Batch deactivated. Its history has been kept.");
    } catch (error) {
        showNotice(error.message || "Could not deactivate the batch.", true);
    }
}

elements.form.addEventListener("reset", () => {
    editingBatchId = null;
    elements.formTitle.textContent = "Add a batch";
    elements.formSubmit.textContent = "Save batch";
    elements.newCategoryField.hidden = true;
    elements.form.elements.newCategoryName.required = false;
    updateExpirationDateMinimum();
});

document.querySelector("[data-cancel-form]").addEventListener("click", () => {
    elements.form.reset();
    showView("inventory");
});

elements.form.addEventListener("submit", async event => {
    event.preventDefault();
    hideNotice();

    if (!elements.form.reportValidity()) {
        return;
    }

    const formData = new FormData(elements.form);
    const request = {
        productName: formData.get("productName").trim(),
        categoryId: null,
        quantity: Number(formData.get("quantity")),
        storageLocation: formData.get("storageLocation").trim(),
        expirationDate: formData.get("expirationDate"),
        expirationDateType: formData.get("expirationDateType"),
        pastBestBeforeConfirmed: false
    };
    if (request.expirationDateType === "BEST_BEFORE" && request.expirationDate < localTodayValue()) {
        if (!window.confirm("This best-before date has passed. Confirm that the food is still in good condition before saving.")) {
            return;
        }
        request.pastBestBeforeConfirmed = true;
    }

    if (formData.get("categoryId") === "NEW") {
        const categoryName = formData.get("newCategoryName").trim();
        try {
            const categoryResponse = await fetchWithCsrf("/api/categories", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ name: categoryName })
            });
            const categoryResult = await readJsonResponse(categoryResponse);
            if (!categoryResponse.ok) {
                throw new Error(categoryResult.message || "Could not create the category.");
            }
            request.categoryId = categoryResult.id;
            if (![...elements.categorySelect.options].some(option => option.value === String(categoryResult.id))) {
                elements.categorySelect.add(new Option(categoryResult.name, categoryResult.id));
            }
            if (![...elements.inventoryCategory.options].some(option => option.value === String(categoryResult.id))) {
                elements.inventoryCategory.add(new Option(categoryResult.name, categoryResult.id));
            }
        } catch (error) {
            showNotice(error.message, true);
            return;
        }
    } else {
        request.categoryId = Number(formData.get("categoryId"));
    }

    try {
        const isEditing = editingBatchId !== null;
        const response = await fetchWithCsrf(isEditing ? `${API_URL}/${editingBatchId}` : API_URL, {
            method: isEditing ? "PUT" : "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(request)
        });

        const result = await readJsonResponse(response);
        if (!response.ok) {
            throw new Error(result.message || (isEditing ? "Could not update the batch." : "Could not save the batch."));
        }

        editingBatchId = null;
        elements.form.reset();
        if (!await loadBatches()) {
            showNotice("Batch saved, but the inventory could not be refreshed.", true);
            return;
        }
        showView("inventory");
        showNotice(isEditing ? "Batch updated successfully." : "Batch added successfully.");
    } catch (error) {
        showNotice(error.message || "Could not save the batch.", true);
    }
});

async function loadCategories() {
    try {
        const response = await fetch("/api/categories");
        if (!response.ok) {
            throw new Error("Could not load categories.");
        }
        const categories = await readJsonResponse(response);
        const select = elements.categorySelect;
        const inventorySelect = elements.inventoryCategory;
        for (const category of categories) {
            select.add(new Option(category.name, category.id));
            inventorySelect.add(new Option(category.name, category.id));
        }
        const searchParams = new URLSearchParams(window.location.search);
        const initialStatus = searchParams.get("status");
        if (["EXPIRED", "RED", "YELLOW", "GREEN"].includes(initialStatus)) {
            elements.inventoryStatus.value = initialStatus;
        }
    } catch (error) {
        showNotice(error.message, true);
    }
}

elements.categorySelect.addEventListener("change", () => {
    const isNewCategory = elements.categorySelect.value === "NEW";
    elements.newCategoryField.hidden = !isNewCategory;
    elements.form.elements.newCategoryName.required = isNewCategory;
    if (isNewCategory) {
        elements.form.elements.newCategoryName.focus();
    }
});

loadCategories().then(loadBatches);