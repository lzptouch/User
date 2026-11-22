// 与后端 @Pattern 同源的正则：见 docs/api 契约
export const rules = {
  username: /^[a-zA-Z]\w{3,15}$/,                                    // 4-16位字母数字下划线，字母开头
  password: /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,20}$/,               // 8-20位，含大小写+数字
  phone: /^1[3-9]\d{9}$/
}

export function passwordStrength(pwd) {
  if (!pwd) return { score: 0, label: '' }
  let score = 0
  if (pwd.length >= 8) score++
  if (/[a-z]/.test(pwd) && /[A-Z]/.test(pwd)) score++
  if (/\d/.test(pwd)) score++
  if (/[^a-zA-Z0-9]/.test(pwd)) score++
  const labels = ['弱', '弱', '中', '强', '很强']
  return { score, label: labels[score] }
}
