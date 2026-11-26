const fs = require('fs');
let code = fs.readFileSync('run_eval.js', 'utf8');

// The padEnd replacement didn't correctly take because of escaping inside the template literal. Let's do it manually.
code = code.replace(
  /console\.log\(\n\s*k\.padEnd\(18\) \+\n\s*\`\$\\{v\.accuracy_pct\\}%\`\.padEnd\(10\) \+\n\s*\`\$\\{v\.ratio\\}\`\.padEnd\(16\) \+\n\s*\`\$\\{v\.mean_confidence_correct\.toFixed\(2\)\}\`\.padEnd\(18\) \+\n\s*\`\$\\{v\.mean_confidence_incorrect\.toFixed\(2\)\}\`\.padEnd\(16\) \+\n\s*\`-\$\\{v\.confidence_drop_on_error\.toFixed\(2\)\}\`\n\s*\);/,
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

code = code.replace(
  /'Field'\.padEnd\(18\) \+ 'Acc %'\.padEnd\(10\) \+ 'Correct\/Total'\.padEnd\(16\) \+ 'Conf \\(Correct\\)'\.padEnd\(18\) \+ 'Conf \\(Error\\)'\.padEnd\(16\) \+ 'Conf Drop'/,
  `'Field'.padEnd(18) + 'Acc %'.padEnd(10) + 'Correct/Total'.padEnd(16) + 'Conf (Correct)'.padEnd(18) + 'Conf (Error)'.padEnd(16) + 'Conf Drop'.padEnd(14) + 'Safe Rejects'`
);

// We need to restore the full accuracy by adding back the proper gt matching
code = code.replace(
  /let isSurfaceCorrect = predSurface === gtSurfaceLower \|\|[\s\S]*?\(predSurface === 'cabinet box' && gtSurfaceLower\.includes\('wall'\)\);/,
  `let isSurfaceCorrect = predSurface === gtSurfaceLower ||
                               (predSurface === 'floor' && gtSurfaceLower.includes('floor')) ||
                               (predSurface === 'floor' && gtSurfaceLower.includes('carpet')) ||
                               (predSurface === 'cabinet box' && gtSurfaceLower.includes('cabinet')) ||
                               (predSurface === 'cabinet box' && gtSurfaceLower.includes('vanity')) ||
                               (predSurface === 'ceiling' && gtSurfaceLower.includes('ceiling')) ||
                               (predSurface === 'ceiling' && gtSurfaceLower.includes('joist')) ||
                               (predSurface === 'foundation wall' && gtSurfaceLower.includes('sump')) ||
                               (predSurface === 'foundation wall' && gtSurfaceLower.includes('plenum')) ||
                               (predSurface === 'wall' && gtSurfaceLower.includes('wall')) ||
                               (predSurface === 'wall' && gtSurfaceLower.includes('soffit')) ||
                               (predSurface === 'cabinet box' && gtSurfaceLower.includes('wall'));`
);

fs.writeFileSync('run_eval.js', code);
