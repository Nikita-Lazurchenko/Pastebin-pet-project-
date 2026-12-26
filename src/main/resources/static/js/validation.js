document.addEventListener('DOMContentLoaded', function () {
    const MIN_PASSWORD_LENGTH = 6;
    const MAX_PASSWORD_BYTES = 72;

    function passwordByteLength(value) {
        return new TextEncoder().encode(value).length;
    }

    function setElementError(inputId, errorId, message, isValid) {
        const input = document.getElementById(inputId);
        const errorSpan = document.getElementById(errorId);
        if (!input) {
            return;
        }

        input.style.borderColor = isValid ? '#2ecc71' : '#e74c3c';
        if (errorSpan) {
            errorSpan.textContent = isValid ? '' : message;
            errorSpan.style.display = isValid ? 'none' : 'block';
            errorSpan.style.color = '#e74c3c';
            errorSpan.style.fontSize = '12px';
        }
    }

    function updateSubmitButton(button, isValid) {
        if (!button) {
            return;
        }
        button.disabled = !isValid;
        button.style.opacity = isValid ? '1' : '0.5';
        button.style.cursor = isValid ? 'pointer' : 'not-allowed';
    }

    function initRegistrationValidation() {
        const form = document.getElementById('registrationForm');
        if (!form) {
            return;
        }

        const submitBtn = document.getElementById('submitBtn');
        const username = document.getElementById('username');
        const email = document.getElementById('email');
        const password = document.getElementById('password');
        const confirm = document.getElementById('confirm-password');
        if (!username || !email || !password || !confirm) {
            return;
        }

        function validateForm() {
            const usernameRegex = /^[a-zA-Z0-9_]{3,50}$/;
            const isUsernameValid = usernameRegex.test(username.value);
            setElementError('username', 'usernameError', 'От 3 до 50 символов (латиница, цифры, _)', isUsernameValid);

            const isEmailValid = email.checkValidity() && email.value.length <= 255;
            setElementError('email', 'emailError', 'Введите корректный email', isEmailValid);

            const bytes = passwordByteLength(password.value);
            const isPassLongEnough = password.value.length >= MIN_PASSWORD_LENGTH && bytes >= MIN_PASSWORD_LENGTH;
            const isPassNotTooLong = bytes <= MAX_PASSWORD_BYTES;
            setElementError('password', 'passwordError',
                isPassNotTooLong ? 'Минимум 6 символов' : 'Пароль слишком длинный (не более 72 байт)',
                isPassLongEnough && isPassNotTooLong);

            const doMatch = password.value === confirm.value && confirm.value !== '';
            setElementError('confirm-password', 'confirmError', 'Пароли не совпадают', doMatch);

            updateSubmitButton(submitBtn, isUsernameValid && isEmailValid && isPassLongEnough && isPassNotTooLong && doMatch);
        }

        form.addEventListener('input', validateForm);
        validateForm();
    }

    function initChangePasswordValidation() {
        const form = document.getElementById('changePasswordForm');
        if (!form) {
            return;
        }

        const submitBtn = document.getElementById('submitBtn');
        const password = document.getElementById('password');
        const confirm = document.getElementById('confirm-password');
        if (!password || !confirm) {
            return;
        }

        function validateForm() {
            const bytes = passwordByteLength(password.value);
            const isPasswordValid = password.value.length >= MIN_PASSWORD_LENGTH
                && bytes >= MIN_PASSWORD_LENGTH
                && bytes <= MAX_PASSWORD_BYTES;
            setElementError('password', 'passwordError',
                bytes > MAX_PASSWORD_BYTES ? 'Пароль слишком длинный (не более 72 байт)' : 'Минимум 6 символов',
                isPasswordValid);

            const doMatch = password.value === confirm.value && confirm.value !== '';
            setElementError('confirm-password', 'confirmError', 'Пароли не совпадают', doMatch);

            updateSubmitButton(submitBtn, isPasswordValid && doMatch);
        }

        form.addEventListener('input', validateForm);
        validateForm();
    }

    initRegistrationValidation();
    initChangePasswordValidation();
});
