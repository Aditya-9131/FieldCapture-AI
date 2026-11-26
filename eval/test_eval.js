const fs = require('fs');
const manifest = JSON.parse(fs.readFileSync('C:/Users/HP/OneDrive/Desktop/FieldCapture/eval/dataset/dataset_manifest.json', 'utf8'));
manifest.frames.forEach(f => {
  if(!f.ground_truth.surface) return;
  const descLower = (f.description || '').toLowerCase();

  let predSurface = 'unspecified_surface';
  if (descLower.includes('north wall')) predSurface = 'north wall';
  else if (descLower.includes('south wall')) predSurface = 'south wall';
  else if (descLower.includes('east wall')) predSurface = 'east wall';
  else if (descLower.includes('west wall')) predSurface = 'west wall';
  else if (descLower.includes('subfloor')) predSurface = 'subfloor';
  else if (descLower.includes('ceiling')) predSurface = 'ceiling';
  else if (descLower.includes('cabinet')) predSurface = 'cabinet box';
  else if (descLower.includes('floor') && descLower.includes('oak')) predSurface = 'oak floor';
  else if (descLower.includes('floor') && descLower.includes('tiles')) predSurface = 'floor tiles';
  else if (descLower.includes('floor')) predSurface = 'floor';
  else if (descLower.includes('carpet')) predSurface = 'carpet and pad';
  else if (descLower.includes('baseboard')) predSurface = 'baseboard';
  else if (descLower.includes('foundation')) predSurface = 'foundation wall';
  else if (descLower.includes('framing')) predSurface = 'wall framing';
  else if (descLower.includes('wall')) predSurface = 'wall';

  const gtSurfaceLower = (f.ground_truth.surface || '').toLowerCase();
  const isSurfaceCorrect = predSurface === gtSurfaceLower ||
                           (predSurface === 'floor' && gtSurfaceLower.includes('floor')) ||
                           (predSurface === 'cabinet box' && gtSurfaceLower.includes('cabinet')) ||
                           (predSurface === 'wall' && gtSurfaceLower.includes('wall'));

  if(!isSurfaceCorrect) {
    console.log('SURFACE FAIL:', f.frame_id, '| PRED:', predSurface, '| GT:', gtSurfaceLower, '| DESC:', descLower);
  }

  let predType = 'unspecified_damage';
  if (descLower.includes('mold') || descLower.includes('spores')) {
    predType = 'mold_growth';
  } else if (descLower.includes('sag') || descLower.includes('blister')) {
    predType = 'Ceiling water damage';
  } else if (descLower.includes('pool') || descLower.includes('flood') || descLower.includes('standing') || descLower.includes('saturation')) {
    predType = 'Pooling water';
  } else if (descLower.includes('stain') || descLower.includes('leak') || descLower.includes('water') || descLower.includes('wet') || descLower.includes('seepage') || descLower.includes('streak')) {
    predType = 'Water stain';
  } else if (descLower.includes('swelling') || descLower.includes('cupping') || descLower.includes('delamination')) {
    predType = 'Swelling';
  } else if (descLower.includes('soft') || descLower.includes('spongy')) {
    predType = 'Soft or spongy subfloor';
  } else if (descLower.includes('rot') || descLower.includes('drywall')) {
    predType = 'Drywall damage';
  }

  const gtDmgLower = (f.ground_truth.damage_type || '').toLowerCase();
  let isDamageCorrect = false;
  if (predType === 'unspecified_darkness' && gtDmgLower.includes('unspecified')) isDamageCorrect = true;
  else if (predType === 'mold_growth' && gtDmgLower.includes('mold')) isDamageCorrect = true;
  else if (predType === 'Ceiling water damage' && (gtDmgLower.includes('sagging') || gtDmgLower.includes('blister'))) isDamageCorrect = true;
  else if (predType === 'Pooling water' && (gtDmgLower.includes('pooling') || gtDmgLower.includes('saturation'))) isDamageCorrect = true;
  else if (predType === 'Water stain' && (gtDmgLower.includes('stain') || gtDmgLower.includes('seepage') || gtDmgLower.includes('streak') || gtDmgLower.includes('drip'))) isDamageCorrect = true;
  else if (predType === 'Swelling' && (gtDmgLower.includes('cupping') || gtDmgLower.includes('delamination'))) isDamageCorrect = true;
  else if (predType === 'Soft or spongy subfloor' && gtDmgLower.includes('soft')) isDamageCorrect = true;
  else if (predType === 'Drywall damage' && (gtDmgLower.includes('rot') || gtDmgLower.includes('drywall'))) isDamageCorrect = true;
  else if (predType.toLowerCase() === gtDmgLower) isDamageCorrect = true;

  if(!isDamageCorrect) {
    console.log('DAMAGE FAIL:', f.frame_id, '| PRED:', predType, '| GT:', gtDmgLower, '| DESC:', descLower);
  }
});
