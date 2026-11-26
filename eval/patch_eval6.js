const fs = require('fs');
let code = fs.readFileSync('run_eval.js', 'utf8');

// The Safe Rejects logging replace statement failed because the original text didn't match.
code = code.replace(
  /console\.log\(\n\s*k\.padEnd\(18\) \+\n\s*\`\$\\{v\.accuracy_pct\\}%\`\.padEnd\(10\) \+\n\s*\`\$\\{v\.ratio\\}\`\.padEnd\(16\) \+\n\s*\`\$\\{v\.mean_confidence_correct\.toFixed\(2\)\}\`\.padEnd\(18\) \+\n\s*\`\$\\{v\.mean_confidence_incorrect\.toFixed\(2\)\}\`\.padEnd\(16\) \+\n\s*\`-\$\\{v\.confidence_drop_on_error\.toFixed\(2\)\}\`\.padEnd\(14\) \+\n\s*\`\$\\{v\.safe_rejects \|\| 0\\}\`\n\s*\);/,
  `console.log(
      k.padEnd(18) +
      \`\${v.accuracy_pct}%\`.padEnd(10) +
      \`\${v.ratio}\`.padEnd(16) +
      \`\${v.mean_confidence_correct.toFixed(2)}\`.padEnd(18) +
      \`\${v.mean_confidence_incorrect.toFixed(2)}\`.padEnd(16) +
      \`-\${v.confidence_drop_on_error.toFixed(2)}\`.padEnd(14) +
      \`\${v.safe_rejects || 0}\`
    );`
);

fs.writeFileSync('run_eval.js', code);